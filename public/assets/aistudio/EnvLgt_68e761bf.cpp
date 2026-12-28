/*

ENVLGT.CPP - Environmental light system

Revision history:

10/15/99	AB	Initial Version (Some code moved from WEATHER.CPP/H)

*/

#include <stdio.h>
#include <stdlib.h>
#include <math.h>
#include <string.h>
#include <ctype.h>

#include "global.h"
#include "envlgt.h"
#include "simobj.h"
#include "ground.h"
#include "main.h"
#include "cockpit.h"
#include "game.h"
#include "matrix.h"
#include "view.h"
#include "simmath.h"
#include "engine.h"
#include "keys.h"
#include "displist.h"
#include "blimp.h"
#include "editor.h"
#include "2d.h"
#include "3d.h"
#include "mini3d.h"
#include "trstream.h"
#include "race.h"

/////////////////////////////////////////////////////////////////////////////
//
// Global class definition
//
/////////////////////////////////////////////////////////////////////////////

CEnvLight	ourEnvLight;
CEnvLight	*gEnvLight = &ourEnvLight;

/////////////////////////////////////////////////////////////////////////////
//
// Externals
//
/////////////////////////////////////////////////////////////////////////////

extern int	gHeadlightFlag;
extern int	detailLevel;
extern int	groundMirrorFlag;
extern int	virtualViewHeading;

static float fRand(float min, float max) {
	return min + (rand() * (max - min) * (1.0F / (float)RAND_MAX));
}

/////////////////////////////////////////////////////////////////////////////
//
// Globals
//
/////////////////////////////////////////////////////////////////////////////

// NOTE: This list should match the envLightType enum list!!

char	*envLightTypeList[] = {
	"Point",
	"Directed"
};

char	*envLightSourceOrientList[] = {
	"Aligned",
	"Facing H",
	"Facing PBH",
};

/////////////////////////////////////////////////////////////////////////////
//
// Consts
//
/////////////////////////////////////////////////////////////////////////////

const int	LOW_DETAIL_CONE    = 0;
const int	MEDIUM_DETAIL_CONE = 1;
const int	HIGH_DETAIL_CONE   = 2;

const int	maxConeSides   = 10;
const int	coneSides[3]   = { 6, 8, maxConeSides };
const int	maxVertexCount = maxConeSides * 2;
const int	maxFaceCount   = maxConeSides * 2 * 2;

/////////////////////////////////////////////////////////////////////////////
//
// Locals
//
/////////////////////////////////////////////////////////////////////////////

static truckLightStruct trainHeadLight;
static truckLightStruct trainTailLight;
static truckLightStruct blimpLeftLight;
static truckLightStruct blimpRightLight;
static truckLightStruct blimpTailLight;
static truckLightStruct heliSearchLight;

static CVector kludgeVector;
static CVector *kludgeVectorPtr = NULL;//&kludgeVector;// = &heliSearchLight.bpos;

static SD3DLVertex	*vList = NULL;

static unsigned short	pListSource[2 * 3];
static unsigned short	pListCone[3][maxConeSides * 2 * 2 * 3];

static float		sinListCone[3][maxConeSides];
static float		cosListCone[3][maxConeSides];

#ifdef WINCE
static textureStruct	flareTexture = { MRGL_TEXTURE,0,"FLARE.RAW" };
#else
static textureStruct	flareTexture = { MRGL_TEXTURE,0,"FLARE2.RAW" };
#endif

/////////////////////////////////////////////////////////////////////////////
//
// CEnvLight class
//
/////////////////////////////////////////////////////////////////////////////

CEnvLight::CEnvLight() {
	lightCount = 0;
	for (int i = 0; i < MAX_ENV_LIGHTS; i++) {
		lightList[i].number = i;
		initLight(&lightList[i]);
	}
}

CEnvLight::~CEnvLight() {
}

/*

	CEnvLight::initLight - Initialize light variables

*/

void	CEnvLight::initLight(envLightStruct *l) {
	l->type = ENV_LIGHT_POINT;
	l->wPos.zero();
	l->wOrient.zero();
	l->initWOrient.zero();
	l->headingSpinSpeed = 0.0f;
	l->sourceRadius = 0.0f;
	l->coneLength = 0.0f;
	l->coneRimRadius = 0.0f;
	l->coneBaseRadius = 0.0f;
	l->sourceTexture.name[0] = '\0';
	l->coneTexture.name[0] = '\0';
	l->sourceOrient = ENV_LIGHT_SOURCE_ALIGNED;
	l->intensity = 0;
	l->msOn = 0;
	l->msOff = 0;
	l->createsLensFlare = 0;
	l->parent = NULL;
	l->bodyToParentXForm.identity();
}

/*

	CEnvLight::initLight - Reset light variables

*/

void	CEnvLight::resetLight(envLightStruct *l) {
	l->wOrient = l->initWOrient;
	l->dirMat.genMatrix(l->wOrient);
}

/*

	CEnvLight::load - Load lights from file

*/

void	CEnvLight::load(CInStream &file) {
	int	i, parent;

	file.scanf("%d\n",&lightCount);

	for (i = 0; i < lightCount; i++) {
		file.skipLine();

		envLightStruct *l = &lightList[i];

		file.skipLine();
		file.scanf("%d\n",&l->type);
		file.skipLine();
		file.scanf("%f,%f,%f\n",&l->wPos.x,&l->wPos.y,&l->wPos.z);
		file.skipLine();
		file.scanf("%f,%f,%f\n",&l->initWOrient.p,&l->initWOrient.b,&l->initWOrient.h);
		file.skipLine();
		file.scanf("%f\n",&l->headingSpinSpeed);
		file.skipLine();
		file.scanf("%d,%f,%s\n",&l->sourceOrient,&l->sourceRadius,l->sourceTexture.name);
		file.skipLine();
		file.scanf("%f,%f,%f,%s\n",&l->coneLength,&l->coneBaseRadius,&l->coneRimRadius,l->coneTexture.name);
		file.skipLine();
		file.scanf("%d\n",&l->intensity);
		file.skipLine();
		file.scanf("%d,%d\n",&l->msOn,&l->msOff);
		file.skipLine();
		file.scanf("%d\n",&l->createsLensFlare);
		file.skipLine();
		file.scanf("%d\n",&parent);

		l->parent = (parent >= 1 && parent <= gSit->boxCount) ? &gSit->boxList[parent - 1] : NULL;

		if (stricmp(l->sourceTexture.name,"NULL.RAW") == 0) l->sourceTexture.name[0] = '\0';
		if (stricmp(l->coneTexture.name,"NULL.RAW") == 0) l->coneTexture.name[0] = '\0';
	}

	// Initialize any other variables

	for (i = 0; i < lightCount; i++) {

		envLightStruct *l = &lightList[i];

		// Reset orientation

		resetLight(l);

		// Compute body to parent transformations for boxes attached to a parent box

		computeBodyToParent(l);
	}

}

/*

	CEnvLight::save - Save lights to file

*/

void	CEnvLight::save(COutStream &file) {
	int	i, j;
	char	text[256];
	char	separator[80];

	file.printf("%d\n",lightCount);

	for (i = 0; i < lightCount; i++) {
		sprintf(text,"Environmental light %d of %d",i + 1,lightCount);
		for (j = 0; j < (40 - strlen(text)) - 1; j++) separator[j] = '-';
		separator[j] = '\0';
		file.printf("%s %s\n",text,separator);

		envLightStruct *l = &lightList[i];

		file.printf("type\n");
		file.printf("%d\n",l->type);
		file.printf("wPos\n");
		file.printf("%f,%f,%f\n",l->wPos.x,l->wPos.y,l->wPos.z);
		file.printf("initWOrient\n");
		file.printf("%f,%f,%f\n",l->initWOrient.p,l->initWOrient.b,l->initWOrient.h);
		file.printf("headingSpinSpeed\n");
		file.printf("%f\n",l->headingSpinSpeed);
		file.printf("sourceOrient,sourceRadius,sourceTexture\n");
		file.printf("%d,%f,%s\n",l->sourceOrient,l->sourceRadius,(l->sourceTexture.name[0] != '\0') ? l->sourceTexture.name : "NULL.RAW");
		file.printf("coneLength,coneBaseRadius,coneRimRadius,coneTexture\n");
		file.printf("%f,%f,%f,%s\n",l->coneLength,l->coneBaseRadius,l->coneRimRadius,(l->coneTexture.name[0] != '\0') ? l->coneTexture.name : "NULL.RAW");
		file.printf("intensity\n");
		file.printf("%d\n",l->intensity);
		file.printf("msOn,msOff\n");
		file.printf("%d,%d\n",l->msOn,l->msOff);
		file.printf("createsLensFlare\n");
		file.printf("%d\n",l->createsLensFlare);
		file.printf("parent\n");
		file.printf("%d\n",l->parent ? (l->parent->number + 1) : 0);
	}

}

/*

	CEnvLight::init - Initialize all lights

*/

void	CEnvLight::init() {

	// Allocate 32-byte aligned vertex array

	vList = (SD3DLVertex *)g3D->alloc32(maxVertexCount);

	// Init vertex array

	SD3DLVertex *v = vList;

	for (int i = 0; i < maxVertexCount; i++, v++) {
		v->reserved = 0;
		v->spec = 0;
	}

	// Init poly arrays

	pListSource[0] = 3;
	pListSource[1] = 0;
	pListSource[2] = 1;
	pListSource[3] = 3;
	pListSource[4] = 1;
	pListSource[5] = 2;

	setupConePolyList(pListCone[0],coneSides[0]);
	setupConePolyList(pListCone[1],coneSides[1]);
	setupConePolyList(pListCone[2],coneSides[2]);

	// Init sin/cos arrays

	setupConeSinCosLists(sinListCone[0],cosListCone[0],coneSides[0]);
	setupConeSinCosLists(sinListCone[1],cosListCone[1],coneSides[1]);
	setupConeSinCosLists(sinListCone[2],cosListCone[2],coneSides[2]);

	// Init all truck lights

	initAllTruckLights();

}

/*

	CEnvLight::kill - Free all light resources

*/

void	CEnvLight::kill() {

	// Free up memory

	g3D->free32(vList);
	vList = NULL;

	// Kill all truck lights

	killAllTruckLights();

}

/*

	CEnvLight::cache - Cache all light textures

*/

void	CEnvLight::cache() {
	int	i, j;

	for (i = 0; i < lightCount; i++) {
		g3D->texture(&lightList[i].sourceTexture);
		g3D->texture(&lightList[i].coneTexture);
	}

	for (i = 0; i < gSit->vehicleCount; i++) {
		for (j = 0; j < gSit->vehicleList[i].numLights; j++) {
			g3D->texture(&gSit->vehicleList[i].lightList[j].sourceTexture);
			g3D->texture(&gSit->vehicleList[i].lightList[j].coneTexture);
		}
	}

	g3D->texture(&trainHeadLight.sourceTexture);
	g3D->texture(&trainHeadLight.coneTexture);
	g3D->texture(&trainTailLight.sourceTexture);
	g3D->texture(&trainTailLight.coneTexture);
	g3D->texture(&blimpLeftLight.sourceTexture);
	g3D->texture(&blimpLeftLight.coneTexture);
	g3D->texture(&blimpRightLight.sourceTexture);
	g3D->texture(&blimpRightLight.coneTexture);
	g3D->texture(&blimpTailLight.sourceTexture);
	g3D->texture(&blimpTailLight.coneTexture);
	g3D->texture(&heliSearchLight.sourceTexture);
	g3D->texture(&heliSearchLight.coneTexture);

	g3D->texture(&flareTexture);

}

/*

	CEnvLight::reset - Reset all lights

*/

void	CEnvLight::reset() {
	resetTruckLights();
}

/*

	CEnvLight::process - Process all lights

*/

void	CEnvLight::process() {
	processLights();
	processAllTruckLights();
}

/*

	CEnvLight::render3D - Render all 3D light effects

*/

void	CEnvLight::render3D() {
	renderLights3D();
	renderAllTruckLights3D();
}

/*

	CEnvLight::draw2D - Draw all 2D light effects

*/

void	CEnvLight::draw2D() {
	drawAllTruckLights2D();
}

/*

	CEnvLight::addGroundLights - Add lights to the ground lighting list

*/

#define ENVLIGHT_DIST	100.0f
#define ENVLIGHT_RAD	64.0f

#define	HEADLIGHT_DIST	75.0f
#define	HEADLIGHT_RAD	64.0f
#define	HEADLIGHT_INT	0xf000

#define TRAINLIGHT_DIST	100.0f
#define TRAINLIGHT_RAD	64.0f
#define	TRAINLIGHT_INT	0xffff

static void	drawRay(point *s, point *e, int drawColor) {
	orginStruct	o;
	point	p;

	p.x = p.y = p.z = 0;
	o.p = *s;
	orgin(&o);
	rotatePoint(0,&p);
	o.p = *e;
	orgin(&o);
	rotatePoint(1,&p);

	colorStruct c;
	c.color = -drawColor;
	color(&c);
	outline2Struct ol;
	ol.n = 2; ol.plist[0] = 0; ol.plist[1] = 1;
	gEditor->zoutline((outlineStruct*)&ol);
}

static void	drawRay(CVector *s, CVector *e, int drawColor) {
	point	sp, ep;

	s->cvtToPoint(&sp);
	e->cvtToPoint(&ep);
	drawRay(&sp,&ep,drawColor);
}

// @AB 2.24.00 - This header is needed for debugging only
#include "mtmfont.h"

void	CEnvLight::addGroundLights() {
	int	i;

	// Add environmental lights

	for (i = 0; i < lightCount; i++) {

		envLightStruct *l = &lightList[i];

		// Make sure the light should illuminate ground

		if (l->intensity <= 0) continue;

		// See if the light blinks, and if so, if it is currently off

		if (l->msOff > 0) {
			int j = int(gameTime * (1000.0f / 65536.0f)) % (l->msOn + l->msOff);
			if (j >= l->msOn) continue;
		}

		// Add light

//		point	p;
//		int	intensity = l->intensity;
//
//		if (l->type == ENV_LIGHT_DIRECTED) {
//			// Build ray
//			CVector iRayDelta;
//			iRayDelta.x = l->dirMat.m3;
//			iRayDelta.y = l->dirMat.m6;
//			iRayDelta.z = l->dirMat.m9;
//			// Make it a really long ray
//			iRayDelta *= (gGround->getVisibility() * gGround->groundXZ);
//			// Get end of ray
//			CVector wRayEnd = l->wPos + iRayDelta;
//			// Intersect ray with ground
//			CVector wIntPos = gGround->rayWorldIntersectionPos(&l->wPos,&wRayEnd);
//			// Draw test ray (for debugging)
////			drawRay(&l->wPos,&wRayEnd,STATIC_LHT_RED);
//			// Bail if no intersection
//			if (wIntPos.x == 0.0f) continue;
//			// Draw intersection ray (for debugging)
////			drawRay(&l->wPos,&wIntPos,STATIC_LHT_BLK);
//			// Set light position at intersection
//			wIntPos.cvtToPoint(&p);
//			// Get linear falloff scalar
//			wIntPos -= l->wPos;
//			float intensityScalar = 1.0f - wIntPos.approxLength() / (gGround->getVisibility() * gGround->groundXZ);
//			if (intensityScalar < 0.0f) intensityScalar = 0.0f;
//			if (intensityScalar > 1.0f) intensityScalar = 1.0f;
//			// Update intensity
//			intensity *= intensityScalar;
//		} else if (0){//ENV_LIGHT_DIRECTED_RADIAL) {
//			p.x = (l->wPos.x + ENVLIGHT_DIST * l->dirMat.m3) * 256.0f;
////			p.y = (l->wPos.y + ENVLIGHT_DIST * l->dirMat.m6) * 256.0f;
//			p.z = (l->wPos.z + ENVLIGHT_DIST * l->dirMat.m9) * 256.0f;
//			p.y = gGround->groundHeight(p.z,p.x);
//		} else {
//			p.x = (l->wPos.x) * 256.0f;
////			p.y = (l->wPos.y) * 256.0f;
//			p.z = (l->wPos.z) * 256.0f;
//			p.y = gGround->groundHeight(p.z,p.x);
//		}
//
////		gGround->addLight(&p,ENVLIGHT_RAD,intensity);

		CVector	lorient = l->wOrient;
		if (l->type == ENV_LIGHT_POINT) {
			// If point light source, point straight down
			lorient.p = PI * 0.5;
			lorient.b = 0.0f;
			lorient.h = 0.0f;
		}

		gGround->addLight(&l->wPos,&lorient,200.0f,1.0f);

	}

	// Add truck headlights

	for (i = 0; i < gSit->vehicleCount; i++) {

		CVehicle *v = &gSit->vehicleList[i];

		// Make sure this truck has lights

		if (v->numLights <= 0) continue;

		// Make sure the headlights are turned on

		if (v->headlightsOn < 2) continue;

		// Add light

//		point	p;
//		p.x = (v->wPos.x + HEADLIGHT_DIST * v->dirmatrix.m3) * 256.0f;
////		p.y = (v->wPos.y + HEADLIGHT_DIST * v->dirmatrix.m6) * 256.0f;
//		p.z = (v->wPos.z + HEADLIGHT_DIST * v->dirmatrix.m9) * 256.0f;
//		p.y = gGround->groundHeight(p.z,p.x);
////		p.y = newGroundHeight(p.z,p.x,p.y);
////		gGround->addLight(&p,HEADLIGHT_RAD,HEADLIGHT_INT);

		// Move headlights forward and tilt down

		CVector	hpos = v->wPos;
		CVector	horient = v->wOrient;

		// Debug

		static float bPosY   =   8.0f;
		static float bPosZ   =   8.0f;
		static float bPitch  =  10.0f;
		static float FOV     =  90.0f;
		static float falloff = 150.0f;
		static float rgb     =   1.0f;
		static int   showRay =      0;

		if (0) {
			if (gKey->pressedShift() && gKey->debounce(KEY_1)) bPosY   -= 0.5f;
			if (gKey->pressedShift() && gKey->debounce(KEY_2)) bPosY   += 0.5f;
			if (gKey->pressedShift() && gKey->debounce(KEY_3)) bPosZ   -= 0.5f;
			if (gKey->pressedShift() && gKey->debounce(KEY_4)) bPosZ   += 0.5f;
			if (gKey->pressedShift() && gKey->debounce(KEY_5)) bPitch  -= 1.0f;
			if (gKey->pressedShift() && gKey->debounce(KEY_6)) bPitch  += 1.0f;
			if (gKey->pressedShift() && gKey->debounce(KEY_7)) FOV     -= 10.0f;
			if (gKey->pressedShift() && gKey->debounce(KEY_8)) FOV     += 10.0f;
			if (gKey->pressedShift() && gKey->debounce(KEY_9)) falloff -= 10.0f;
			if (gKey->pressedShift() && gKey->debounce(KEY_0)) falloff += 10.0f;
			if (gKey->pressedShift() && gKey->debounce(KEY_FORWARD_BRACKET)) rgb -= 0.1f;
			if (gKey->pressedShift() && gKey->debounce(KEY_REVERSE_BRACKET)) rgb += 0.1f;
			if (gKey->pressedShift() && gKey->debounce(KEY_R)) showRay ^= 1;
			if (bPosY   <   0.0f) bPosY   =   0.0f;
			if (bPosY   >  40.0f) bPosY   =  40.0f;
			if (bPosZ   < -20.0f) bPosZ   = -20.0f;
			if (bPosZ   >  20.0f) bPosZ   =  20.0f;
			if (bPitch  <   0.0f) bPitch  =   0.0f;
			if (bPitch  >  80.0f) bPitch  =  80.0f;
			if (FOV     <  10.0f) FOV     =  10.0f;
			if (FOV     > 170.0f) FOV     = 170.0f;
			if (falloff <  10.0f) falloff =  10.0f;
			if (falloff > 900.0f) falloff = 900.0f;
			if (rgb     <   0.0f) rgb     =   0.0f;
			if (rgb     >   9.0f) rgb     =   9.0f;
			gMediumFont->drawTextF(1,1   ,STATIC_RED,STATIC_BLK,"1/2  bPosY    : %.1f ft",bPosY);
			gMediumFont->drawTextF(1,1+15,STATIC_RED,STATIC_BLK,"3/4  bPosZ    : %.1f ft",bPosZ);
			gMediumFont->drawTextF(1,1+30,STATIC_RED,STATIC_BLK,"5/6  bPitch   : %.1f degs",bPitch);
			gMediumFont->drawTextF(1,1+45,STATIC_RED,STATIC_BLK,"7/8  FOV      : %.1f degs",FOV);
			gMediumFont->drawTextF(1,1+60,STATIC_RED,STATIC_BLK,"9/0  falloff  : %.1f ft",falloff);
			gMediumFont->drawTextF(1,1+75,STATIC_RED,STATIC_BLK,"[/]  rgb      : %.1f %.1f %.1f",rgb,rgb,rgb);
			gMediumFont->drawTextF(1,1+90,STATIC_RED,STATIC_BLK,"R    draw ray");

			hpos.x += bPosY * v->dirmatrix.m2;
			hpos.y += bPosY * v->dirmatrix.m5;
			hpos.z += bPosY * v->dirmatrix.m8;
			hpos.x += bPosZ * v->dirmatrix.m3;
			hpos.y += bPosZ * v->dirmatrix.m6;
			hpos.z += bPosZ * v->dirmatrix.m9;
			horient.p += fabs(DEG2RAD(bPitch));

			if (showRay) {
				CMatrix m;
				m.genMatrix(horient);
				CVector hend;
				hend.x = m.m3;
				hend.y = m.m6;
				hend.z = m.m9;
				hend *= 1000.0f;
				hend += hpos;
				drawRay(&hpos,&hend,STATIC_LHT_RED);
			}
		}

		if (0) {
			truckLightStruct *leftLight = &gMainView->vehicleCamera->lightList[0];
			truckLightStruct *rightLight = &gMainView->vehicleCamera->lightList[1];
			float scalar = 0.01f;
			if (gKey->pressedShift()) scalar *= 10.0f;
			if (gKey->debounce(KEY_5)) leftLight->bpos.x += scalar;
			if (gKey->debounce(KEY_6)) leftLight->bpos.x -= scalar;
			if (gKey->debounce(KEY_7)) leftLight->bpos.y += scalar;
			if (gKey->debounce(KEY_8)) leftLight->bpos.y -= scalar;
			if (gKey->debounce(KEY_9)) leftLight->bpos.z += scalar;
			if (gKey->debounce(KEY_0)) leftLight->bpos.z -= scalar;
			rightLight->bpos = leftLight->bpos;
			rightLight->bpos.x = -rightLight->bpos.x;
			gMediumFont->drawTextF(1,1   ,STATIC_GRY,fNO_SHADOW,"x : %.2f",leftLight->bpos.x);
			gMediumFont->drawTextF(1,1+15,STATIC_GRY,fNO_SHADOW,"y : %.2f",leftLight->bpos.y);
			gMediumFont->drawTextF(1,1+30,STATIC_GRY,fNO_SHADOW,"z : %.2f",leftLight->bpos.z);
		}

		// Okay, really add light

		if (0) {
			gGround->addLight(&hpos,&horient,falloff,1.0f / tan(DEG2RAD(FOV / 2.0f)),rgb,rgb,rgb);
		} else {
			float lf = v->specialParts.lightFalloff;
			float lz = v->specialParts.lightZoom;
			float li = v->specialParts.lightIntensity;

			CVector averageOrient;
			if (v->lightList[0].type != TRUCK_LIGHT_HEAD || 
			    v->lightList[1].type != TRUCK_LIGHT_HEAD) {
				averageOrient.p = DEG2RAD(10.0f);
				averageOrient.h = DEG2RAD(0.0f);
			} else {
				CVector o1, o2;
				o1.p = -v->lightList[0].pitch;
				o2.p = -v->lightList[1].pitch;
				o1.b = 0.0f;
				o2.b = 0.0f;
				o1.h = v->lightList[0].heading;
				o2.h = v->lightList[1].heading;
				CQuat q1 = euler2quat_L2P(o1);
				CQuat q2 = euler2quat_L2P(o2);
				q1 = slerp(q1,q2,0.5f);
				averageOrient = quat2euler_L2P(q1);
			}
			if (averageOrient.p > DEG2RAD(10.0f)) averageOrient.p = DEG2RAD(10.0f);

//			if (v == gMainView->vehicleCamera) {
//				gMediumFont->drawTextF(1,1,STATIC_BLU,fNO_SHADOW,"i:%.2f p:%.2f h:%.2f f:%.2f",
//					v->specialParts.lightIntensity,
//					RAD2DEG(averageOrient.p),
//					RAD2DEG(averageOrient.h),
//					v->smashForce
//				);
//			}

			if (gView->viewmode == VIEW_COCKPIT && 
			    v->localPlayerIndex >= 0 && 
			    v->localPlayerIndex < gRace->getLocalPlayerCount()) {
				// View is inside truck
				hpos.x +=  1.5f * v->dirmatrix.m2;
				hpos.y +=  1.5f * v->dirmatrix.m5;
				hpos.z +=  1.5f * v->dirmatrix.m8;
				hpos.x += -1.0f * v->dirmatrix.m3;
				hpos.y += -1.0f * v->dirmatrix.m6;
				hpos.z += -1.0f * v->dirmatrix.m9;
				horient.p += averageOrient.p + DEG2RAD(2.0f);
				horient.h += averageOrient.h;
//				gGround->addLight(&hpos,&horient,200.0f,1.0f / tan(DEG2RAD(100.0f / 2.0f)),5.0f,5.0f,5.0f);
				#ifdef WINCE
					li *= 0.5f;
				#endif
				gGround->addLight(&hpos,&horient,lf,lz,li,li,li);
			} else {
				// View is outside truck
				hpos.x +=  8.0f * v->dirmatrix.m2;
				hpos.y +=  8.0f * v->dirmatrix.m5;
				hpos.z +=  8.0f * v->dirmatrix.m8;
				hpos.x +=  8.0f * v->dirmatrix.m3;
				hpos.y +=  8.0f * v->dirmatrix.m6;
				hpos.z +=  8.0f * v->dirmatrix.m9;
				horient.p += averageOrient.p;
				horient.h += averageOrient.h;
//				gGround->addLight(&hpos,&horient,200.0f,1.0f / tan(DEG2RAD(100.0f / 2.0f)),4.0f,4.0f,4.0f);
				li *= 0.8f;
				#ifdef WINCE
					li *= 0.5f;
				#endif
				gGround->addLight(&hpos,&horient,lf,lz,li,li,li);
			}
		}

	}

	return;

	// Add train lights

	for (i = 0; i < gSit->trainCount; i++) {

		// Locate the train

		CBox *b = gSit->trainList[i];

		// Is it the engine?

		if (b->trainFlags & 1) {

			// Add a light in front of the train

			point	p;
			p.x = (b->wPos.x + TRAINLIGHT_DIST * b->dirmatrix.m3) * 256.0f;
//			p.y = (b->wPos.y + TRAINLIGHT_DIST * b->dirmatrix.m6) * 256.0f;
			p.z = (b->wPos.z + TRAINLIGHT_DIST * b->dirmatrix.m9) * 256.0f;
			p.y = gGround->groundHeight(p.z,p.x);
//			p.y = newGroundHeight(p.z,p.x,p.y);
//			gGround->addLight(&p,TRAINLIGHT_RAD,TRAINLIGHT_INT);

		}
	}

}

/////////////////////////////////////////////////////////////////////////////
//
// Process routines
//
/////////////////////////////////////////////////////////////////////////////

/*

	processLight

*/

static void	processLight(envLightStruct *l) {

	// Check if light rotates

	if (l->headingSpinSpeed > 0.0f) {

		// Compute orientation change

		static CVector bAngVel = vzero;
		bAngVel.h = l->headingSpinSpeed;
		CVector	deltaOrient = bAngVel * (float(deltaT) / 65536.0f);
		CMatrix	dOrient;
		dOrient.genMatrix(deltaOrient);

		// Change directional matrix

		l->dirMat = l->dirMat * dOrient;

		// Re-extract angles in case of wrapping

		l->wOrient = l->dirMat.extractPBH();

	} else if (l->parent != NULL && l->parent->mass > 0.0f) {

		// Re-generate direction matrix if light is attached to an object which can move

		l->dirMat.genMatrix(l->wOrient);

	}

}

/*

	CEnvLight::processLights

*/

void	CEnvLight::processLights() {

	// Spin all the lights

	for (int i = 0; i < lightCount; i++) {
		processLight(&lightList[i]);
	}

}

/////////////////////////////////////////////////////////////////////////////
//
// Render routines
//
/////////////////////////////////////////////////////////////////////////////

/*

	renderLight3D

*/

void	CEnvLight::renderLight3D(envLightStruct *l) {
	int	i;

	// Compute brightness of light if we were right in front of it
	float brightnessAt0Dist = 1.0f;

	// See if the light blinks, and if so, if it is currently off
	if (l->msOff > 0) {
		int j = int(gameTime * (1000.0f / 65536.0f)) % (l->msOn + l->msOff);
		if (j >= l->msOn) return;
	}

	// Get eye position
	CVector wEye = g3D->getViewPosition();

	// Get weather
	weatherType weather = gWeather->getWeather();

	// Instance such that the origin is at the center
	// of the light and the z axis is in line with the light

	// Set coordinate origin to center of light
	g3D->setOrigin(gGround->groundWrapXZ(l->wPos));

	// Set reference frame
	g3D->instance(l->wOrient,vzero);

	// Rotate light into view volume
//	STVertex r;
//	g3D->rotatePoint(&vzero.x,&r);
//	if (r.z >= g3D->getFogMax()) {
//		g3D->instanceRestore();
//		return;
//	}
	float	ztest = g3D->rotateZ(&vzero.x);
	if ((ztest >= g3D->getFogMax()) || (ztest < 1.0F)) {
		g3D->instanceRestore();
		return;
	}

	// Scale brightness down due to distance from viewer.  This does
	// linear falloff, which I suppose isn't accurate.  It looks OK though
	float brightness = brightnessAt0Dist * (1.0f - ztest / float(gGround->getVisibility() * gGround->groundXZ));
	if (brightness < 0.2f) brightness = 0.2f;

	// If fog, then adjust opacity
//	if (weather == WEATHER_FOGGY || weather == WEATHER_DENSE_FOG || weather == WEATHER_SNOW) {
//// @AB 1.14.00 - Ground code has changed due to Dreamcast and new 3D engine
////		int f = computeFog(&pos);
//		//!FIXME!
//		int f = 0;
//		brightness *= (0xffff - f) / float(0xffff);
//	}

	// If light source faces the camera, set reference frame
	CVector saveWOrient = l->wOrient;
	if (l->sourceOrient == ENV_LIGHT_SOURCE_FACING_H) {
		CVector viewOrient = g3D->getViewOrientation();
		l->wOrient.h = wrap2Pi(viewOrient.h + PI);
		g3D->instanceRestore();
		g3D->instance(l->wOrient,vzero);
	} else if (l->sourceOrient == ENV_LIGHT_SOURCE_FACING_PBH) {
		CVector viewOrient = g3D->getViewOrientation();
		CVector fOrient;
		fOrient.p = wrapPi(-viewOrient.p);
		fOrient.b = wrapPi(-viewOrient.b);
		fOrient.h = wrap2Pi(viewOrient.h + PI);
		g3D->instanceRestore();
		g3D->instance(fOrient,vzero);
	}

	// Spin us around to see where we are relative to the light
	CVector lEye = wEye - l->wPos;
	CVector lEyeSpun;
	float sh, ch;
	sinCos(&sh,&ch,l->wOrient.h);
	lEyeSpun.x = lEye.x * ch - lEye.z * sh;
	lEyeSpun.y = lEye.y;
	lEyeSpun.z = lEye.z * ch + lEye.x * sh;

	// Compute shading scalar for the lens flare and see if we are behind the light
	float facingMe = 1.0f;
	if (l->sourceOrient != ENV_LIGHT_SOURCE_FACING_PBH) {
		facingMe = lEyeSpun.z / lEyeSpun.approxLength();
	}

	// Set additive blending
	g3D->enableBlend();
	g3D->setDestBlend(eBlendOne);
	g3D->setPolyType(POLY_ZREAD);

	// Draw source of light
	if (facingMe > 0.0f && l->sourceRadius > 0.0f && l->sourceTexture.name[0] != '\0') {

		unsigned int value = (unsigned int)(brightness * facingMe/* * facingMe*/ * 255.0f);
		value = (value << 24) | 0xffffff;

		SD3DLVertex *v = vList;

		CVector p;
		float rad = l->sourceRadius;

		p.x = +rad; p.y = +rad; p.z = 0.0f;
		v->x = p.x;
		v->y = p.y;
		v->z = p.z;
		v->u =   8.0f / 256.0f;
		v->v =   8.0f / 256.0f;
		v->bgra = value;
		v++;
		p.x = -rad;
		v->x = p.x;
		v->y = p.y;
		v->z = p.z;
		v->u = 248.0f / 256.0f;
		v->v =   8.0f / 256.0f;
		v->bgra = value;
		v++;
		p.y = -rad;
		v->x = p.x;
		v->y = p.y;
		v->z = p.z;
		v->u = 248.0f / 256.0f;
		v->v = 248.0f / 256.0f;
		v->bgra = value;
		v++;
		p.x = +rad;
		v->x = p.x;
		v->y = p.y;
		v->z = p.z;
		v->u =   8.0f / 256.0f;
		v->v = 248.0f / 256.0f;
		v->bgra = value;

		// Select texture for source
		g3D->texture(&l->sourceTexture);

		// Render
		g3D->polyList(vList,4,pListSource,2);
	}

	// If light source faces the camera, restore reference frame
	if (l->sourceOrient == ENV_LIGHT_SOURCE_FACING_H || 
	    l->sourceOrient == ENV_LIGHT_SOURCE_FACING_PBH) {
		l->wOrient = saveWOrient;
		g3D->instanceRestore();
		g3D->instance(l->wOrient,vzero);
	}

//@MR 3/2/98 - We really don't need destination blend of one here, so I
//	       won't do it, because it blows up on Riva128, since their
//	       D3D driver is fucked up beyond belief.
	g3D->setDestBlend(eBlendInvSrcAlpha);

	int drawCone = 0;
	if (l->coneLength > 0.0f && 
	    (l->coneBaseRadius > 0.0f || l->coneRimRadius > 0.0f) && 
	    l->coneTexture.name[0] != '\0') {
		drawCone = 1;
	}

	// Check if cone is visible

	if (drawCone) {
		CVector	p;
		unsigned char	code,codeAnd,codeOr;

		// Take origin of cone

		codeOr = codeAnd = g3D->returnCodeWithFog(&vzero.x);

		// And 4 corner points

		p.x = l->coneRimRadius;
		p.y = l->coneRimRadius;
		p.z = l->coneLength;
		code = g3D->returnCodeWithFog(&p.x);
		codeAnd &= code;
		codeOr |= code;
		p.x = -p.x;
		code = g3D->returnCodeWithFog(&p.x);
		codeAnd &= code;
		codeOr |= code;
		p.y = -p.y;
		code = g3D->returnCodeWithFog(&p.x);
		codeAnd &= code;
		codeOr |= code;
		p.x = -p.x;
		code = g3D->returnCodeWithFog(&p.x);
		codeAnd &= code;
		codeOr |= code;

		// If the and of all code points is nonzero, we're not visible

		if (codeAnd != 0) {

			// Cone is offscreen

			drawCone = 0;

		} else {

			// Check if we interset the front clipping plane and if so, turn on
			// the front clipper (console only)

			if (codeOr | 0x10) {
				g3D->enableClipping();
			}

		}

	}

	// Draw cone of light, if it exists

	if (drawCone) {

		// Shove in texture coordinates and brightness values
//@MR 7/19/00 - Make env lights just a tiny bit brighter
//		unsigned int bvalue = (unsigned int)(brightness * 0.03f * 255.0f);
		unsigned int bvalue = (unsigned int)(brightness * 0.04f * 255.0f);
		unsigned int rvalue = (unsigned int)(brightness * 0.00f * 255.0f);
		bvalue = (bvalue << 24) | 0xffffff;
		rvalue = (rvalue << 24) | 0xffffff;

		// Rotate points
		const int detailLevel = MEDIUM_DETAIL_CONE;
		const int numSides = coneSides[detailLevel];

		float	randU = fRand(0.0F,1.0F);

		for (i = 0; i < numSides; i++) {
			SD3DLVertex *vB = &vList[i];
			SD3DLVertex *vR = &vList[i+numSides];

			float s = sinListCone[detailLevel][i];
			float c = cosListCone[detailLevel][i];

			vB->x = c * l->coneBaseRadius;
			vB->y = s * l->coneBaseRadius;
			vB->z = 0.0f;
			vB->bgra = bvalue;
			vB->spec = 0;
			vB->u = randU + (float)i / (float)numSides;
			vB->v = 0.0F;

			vR->x = c * l->coneRimRadius;
			vR->y = s * l->coneRimRadius;
			vR->z = l->coneLength;
			vR->bgra = rvalue;
			vR->spec = 0;
			vR->u = vB->u;
			vR->v = 1.0F;
		}

//		// Compute some random "hash" values.  These values should always compute
//		// to the same thing if the camera and the truck don't move, so
//		// the "dust" shouldn't move.  When the camera or truck moves, we get different dust...
//		float r = l->wPos.x + l->wPos.y + l->wPos.z + lEyeSpun.x + lEyeSpun.y + lEyeSpun.z;
//		float randVal1 = float(int(r * 493) & 65535) * (1.0f / 65535.0f);
//		float randVal2 = float(int(r * 581) & 65535) * (1.0f / 65535.0f);
//
//		// Set up the UVs
//		setupConeVertexListUVs(vList,numSides,l->coneBaseRadius,l->coneRimRadius,randVal1,randVal2);

		// Select texture for cone
		g3D->texture(&l->coneTexture);

		// Render

		g3D->setTextureClamp(0,0);
		g3D->polyList(vList,numSides * 2,pListCone[detailLevel],numSides * 2 * 2);
	}

	// Turn off clipper (console only)

	g3D->disableClipping();

	// Turn off blending
	g3D->disableBlend();
	g3D->setDestBlend(0);
	g3D->setPolyType(POLY_ZBUFFER);

	// Restore instance stack
	g3D->instanceRestore();

}

/*

	CEnvLight::renderLights3D

*/

void	CEnvLight::renderLights3D() {
	int	i;

	// Only draw lights in hardware

//	if (APImode == 0) return;

	// Only draw lights in inclement weather or at night

	if (!(gWeather->wouldLightsShowUp() || gEditor->on())) return;

	// Draw all lights

	for (i = 0; i < lightCount; i++) {

		envLightStruct *l = &lightList[i];

//		#ifdef WINCE
//		l->coneLength = 0.0F;
//		#endif

		// Check parent's priority

		if (l->parent && l->parent->priority > detailLevel) continue;

		// If this is the reflection pass, see if this light is completely below water

		if (groundMirrorFlag) {
			if (l->wPos.y + l->sourceRadius < FXD2FLT8(getWaterLevel())) continue;
		}

		renderLight3D(l);
	}

}

/////////////////////////////////////////////////////////////////////////////
//
// Relationship to parent routines
//
/////////////////////////////////////////////////////////////////////////////

// Compute my position/orientation in my parent's body space, according to 
// my current world position/orientation and my parent's current world 
// position/orientation

void	CEnvLight::computeBodyToParent(envLightStruct *l) {

	// Make sure I have a parent

	if (l->parent == NULL) return;

	// Generate matrix which transforms points from my body space to 
	// world coordinate space

	CXForm	bodyToWorld;
	bodyToWorld.setupLocalToParent(l->wPos,l->wOrient);

	// Generate a matrix which transforms points from world space to my 
	// parent's local coordinate space

	CXForm	worldToParent;
	worldToParent.setupParentToLocal(l->parent->wPos,l->parent->wOrient);

	// Concatonate to generate a matrix which transforms points from my 
	// coordinate space to my parent's coordinate space

	l->bodyToParentXForm = bodyToWorld * worldToParent;

}

// Recompute my world position/orientation from my parent's world 
// position/orientation, and my relative position/orientation within my 
// parent's reference frame

void	CEnvLight::positionRelativeToParent(envLightStruct *l) {

	// Make sure I have a parent

	if (l->parent == NULL) return;

	// Generate a matrix which transforms points from my parent's body 
	// space to world space

	CXForm	parentToWorld;
	parentToWorld.setupLocalToParent(l->parent->wPos,l->parent->wOrient);

	// Concatonate with my body->parent space to generate my new 
	// body->world matrix

	CXForm bodyToWorld = l->bodyToParentXForm * parentToWorld;

	// Extract Euler angles and position

	l->wPos = bodyToWorld.extractPos_L2P();
	l->wOrient = bodyToWorld.extractPBH_L2P();
	l->wOrient.p = wrap2Pi(l->wOrient.p);
	l->wOrient.b = wrap2Pi(l->wOrient.b);
	l->wOrient.h = wrap2Pi(l->wOrient.h);
	if (gEditor->on()) l->initWOrient = l->wOrient;

}

/////////////////////////////////////////////////////////////////////////////
//
// Truck light routines
//
/////////////////////////////////////////////////////////////////////////////

/*

	CEnvLight::resetTruckLights

*/

void	CEnvLight::resetTruckLights() {

	// Configure train head light
	memset(&trainHeadLight, 0, sizeof(trainHeadLight));
	trainHeadLight.type = TRUCK_LIGHT_NON_TRUCK;
	trainHeadLight.initbpos.x = 0.0f;
	trainHeadLight.initbpos.y = 8.0f;
	trainHeadLight.initbpos.z = 15.5f;
	trainHeadLight.radius = 6.0f;
	trainHeadLight.initHeading = 0.0f;
	trainHeadLight.initPitch = 0.0f;
	trainHeadLight.headingSpinSpeed = 0.0f;
	trainHeadLight.coneLength = 125.0f;
	trainHeadLight.coneBaseRadius = 3.5f;
	trainHeadLight.coneRimRadius = 10.0f;
	trainHeadLight.pitch = trainHeadLight.initPitch;
	trainHeadLight.heading = trainHeadLight.initHeading;
	trainHeadLight.bpos = trainHeadLight.initbpos;

	// Configure train tail light
	memset(&trainTailLight, 0, sizeof(trainTailLight));
	trainTailLight.type = TRUCK_LIGHT_NON_TRUCK;
	trainTailLight.initbpos.x = 0.0f;
	trainTailLight.initbpos.y = 0.0f; // will fill this in from the box's scrape points...
	trainTailLight.initbpos.z = -20.0f; // will fill this in from the box's scrape points...
	trainTailLight.radius = 1.0f;
	trainTailLight.initHeading = PI;
	trainTailLight.initPitch = 0.0f;
	trainTailLight.headingSpinSpeed = 0.0f;
	trainTailLight.coneLength = 0.0f;
	trainTailLight.pitch = trainTailLight.initPitch;
	trainTailLight.heading = trainTailLight.initHeading;
	trainTailLight.bpos = trainTailLight.initbpos;

	// Comfigure blimp left "acquisition" lights
	memset(&blimpLeftLight, 0, sizeof(blimpLeftLight));
	blimpLeftLight.type = TRUCK_LIGHT_NON_TRUCK;
	blimpLeftLight.initbpos.x = -7.65f;
	blimpLeftLight.initbpos.y = -11.6f;
	blimpLeftLight.initbpos.z = 8.35f;
	blimpLeftLight.radius = 0.5f;
	blimpLeftLight.initHeading = 0.0f;
	blimpLeftLight.initPitch = 0.0f;
	blimpLeftLight.headingSpinSpeed = PI*0.51f;
	blimpLeftLight.coneLength = 0.0f;
	blimpLeftLight.pitch = blimpLeftLight.initPitch;
	blimpLeftLight.heading = blimpLeftLight.initHeading;
	blimpLeftLight.bpos = blimpLeftLight.initbpos;

	// Setup the right one
	blimpRightLight = blimpLeftLight;
	blimpRightLight.bpos.x = blimpRightLight.initbpos.x = -blimpLeftLight.initbpos.x;
	blimpRightLight.headingSpinSpeed = PI*0.49f;

	// Blimp tail light
	memset(&blimpTailLight, 0, sizeof(blimpTailLight));
	blimpTailLight.type = TRUCK_LIGHT_NON_TRUCK;
	blimpTailLight.initbpos.x = 0.0f;
	blimpTailLight.initbpos.y = 15.2f;
	blimpTailLight.initbpos.z = -26.96f;
	blimpTailLight.radius = 0.5f;
	blimpTailLight.initHeading = 0.0f;
	blimpTailLight.initPitch = 0.0f;
	blimpTailLight.headingSpinSpeed = PI*0.46f;
	blimpTailLight.coneLength = 0.0f;
	blimpTailLight.pitch = blimpTailLight.initPitch;
	blimpTailLight.heading = blimpTailLight.initHeading;
	blimpTailLight.bpos = blimpTailLight.initbpos;

	// Heli search light
	memset(&heliSearchLight, 0, sizeof(heliSearchLight));
	heliSearchLight.type = TRUCK_LIGHT_NON_TRUCK;
	heliSearchLight.initbpos.x = 0.0f;
	heliSearchLight.initbpos.y = 0.0f; 
	heliSearchLight.initbpos.z = 10.0f;
	heliSearchLight.radius = 2.0f;
	heliSearchLight.headingSpinSpeed = 0.0f;
	heliSearchLight.coneLength = 250.0f;
	heliSearchLight.coneBaseRadius = 1.5f;
	heliSearchLight.coneRimRadius = 40.0f;
	heliSearchLight.bpos = heliSearchLight.initbpos;
	// pitch and heading will be filled in on the fly

}

/*

	CEnvLight::initTruckLights

*/

void	CEnvLight::initTruckLights() {

	killTruckLights();

	// Configure train head light
	strcpy(trainHeadLight.coneTexture.name, "lgtcnew1.raw");
	strcpy(trainHeadLight.sourceTexture.name, "lgtsrcw1.raw");

	// Configure train tail light
	strcpy(trainTailLight.coneTexture.name, "lgtcner1.raw");
	strcpy(trainTailLight.sourceTexture.name, "lgtsrcr1.raw");

	// Comfigure blimp left "acquisition" lights
	strcpy(blimpLeftLight.coneTexture.name, "lgtcner1.raw");
	strcpy(blimpLeftLight.sourceTexture.name, "lgtsrcr1.raw");

	// Setup the right one
	blimpRightLight = blimpLeftLight;
	// FIXME Terry says the right light is green, the left one is red.
	//       I need to get a green bitmap!!!

	// Blimp tail light
	strcpy(blimpTailLight.coneTexture.name, "lgtcner1.raw");
	strcpy(blimpTailLight.sourceTexture.name, "lgtsrcr1.raw");

	// Heli search light
	strcpy(heliSearchLight.coneTexture.name, "lgtcnew1.raw");
	strcpy(heliSearchLight.sourceTexture.name, "lgtsrcw1.raw");

	// Make sure default values are set
	resetTruckLights();

}

/*

	CEnvLight::killTruckLights

*/

void	CEnvLight::killTruckLights() {
	// There used to be stuff to do here.  Now there isn't, so it's just a stub
}

/*

	CEnvLight::initAllTruckLights

*/

void	CEnvLight::initAllTruckLights() {
	initTruckLights();
}

/*

	CEnvLight::killAllTruckLights

*/

void	CEnvLight::killAllTruckLights() {
	killTruckLights();
}

/*

	rotatePointNoClip

*/

//static void	rotatePointNoClip(const float *v, STVertex *r) {
//	float	i,j,k;
//
//	// Get view pointer
//
//	SViewStack *vptr = g3D->getViewPtr();
//
//	// Subtract off view pos
//
//	i = v[0] - vptr->xv;
//	j = v[1] - vptr->yv;
//	k = v[2] - vptr->zv;
//
//	// Rotate point
//
//	r->x = i * vptr->m1 + j * vptr->m4 + k * vptr->m7;
//	r->y = i * vptr->m2 + j * vptr->m5 + k * vptr->m8;
//	r->z = i * vptr->m3 + j * vptr->m6 + k * vptr->m9;
//
//	// Project point
//
//	r->w = 1.0F / r->z;
//	r->x2d = r->x * screenSizeX * r->w + screenCenterX;
//	r->y2d = r->y * screenSizeY * r->w + screenCenterY;
//
//}

/*

	drawFlarePolygon

*/

static float	flareBank;

static float	getFlareBank(float x, float y) {
	float dx = x - 0.0f;
	float dy = float(PIXY) - y;
	if (x != 0) {
		return atan(y / x);
	} else {
			return(pi / 2.0F);
	}
}

static void	drawFlarePolygon(const CVector *orient, float rad, unsigned int bgra) {

	// Compute normalized vector from the eye to the light, 
	// so we can make the flare face us

	CVector q = g3D->getViewVector();

	float m = q.approxLength();

	// If the eye is exactly at the top point, then m will be zero and we 
	// would divide by zero.  In this case, we'll just bail

	if (m <= 0.0f) return;

	// Compute vector from center of polygon to one edge - in the current 
	// reference frame

	CVector qPrime = q / m * 1.7f;

	// Rotate light into view volume

//	STVertex r;
//	rotatePointNoClip(&vzero.x,&r);

	// Set instance

	CVector viewOrient = g3D->getViewOrientation();
	CVector fOrient;
	fOrient.p = wrapPi(-viewOrient.p - orient->p);
//	fOrient.b = wrapPi(-viewOrient.b - orient->b + getFlareBank(r.x2d,r.y2d));
	fOrient.b = wrapPi(-viewOrient.b - orient->b + flareBank);
	fOrient.h = wrap2Pi(viewOrient.h + PI - orient->h);
	g3D->instance(fOrient,qPrime);

	// Set up vertices

	SD3DLVertex *v = vList;

	CVector p;

	p.x = +rad; p.y = +rad; p.z = 0.0f;
	v->x = p.x;
	v->y = p.y;
	v->z = p.z;
	v->u =   8.0f / 256.0f;
	v->v =   8.0f / 256.0f;
	v->bgra = bgra;
	v++;
	p.x = -rad;
	v->x = p.x;
	v->y = p.y;
	v->z = p.z;
	v->u = 248.0f / 256.0f;
	v->v =   8.0f / 256.0f;
	v->bgra = bgra;
	v++;
	p.y = -rad;
	v->x = p.x;
	v->y = p.y;
	v->z = p.z;
	v->u = 248.0f / 256.0f;
	v->v = 248.0f / 256.0f;
	v->bgra = bgra;
	v++;
	p.x = +rad;
	v->x = p.x;
	v->y = p.y;
	v->z = p.z;
	v->u =   8.0f / 256.0f;
	v->v = 248.0f / 256.0f;
	v->bgra = bgra;

	// Select texture for flare

	g3D->texture(&flareTexture);

	// Render

	g3D->polyList(vList,4,pListSource,2);

	// Retore instance stack

	g3D->instanceRestore();

}

/*

	CEnvLight::renderTruckLight3D

*/

static int	getLightBGR(truckLightStruct *l, const CVehicle *v) {
//	if (0) {
//		static CVector testRGB = CVector(255,255,255);
//		if (gKey->debounce(KEY_5)) testRGB.x -= 1.0f;
//		if (gKey->debounce(KEY_6)) testRGB.x += 1.0f;
//		if (gKey->debounce(KEY_7)) testRGB.y -= 1.0f;
//		if (gKey->debounce(KEY_8)) testRGB.y += 1.0f;
//		if (gKey->debounce(KEY_9)) testRGB.z -= 1.0f;
//		if (gKey->debounce(KEY_0)) testRGB.z += 1.0f;
//		if (testRGB.x <   0.0f) testRGB.x =   0.0f;
//		if (testRGB.x > 255.0f) testRGB.x = 255.0f;
//		if (testRGB.y <   0.0f) testRGB.y =   0.0f;
//		if (testRGB.y > 255.0f) testRGB.y = 255.0f;
//		if (testRGB.z <   0.0f) testRGB.z =   0.0f;
//		if (testRGB.z > 255.0f) testRGB.z = 255.0f;
//		unsigned int r = (unsigned int)(testRGB.x);
//		unsigned int g = (unsigned int)(testRGB.y);
//		unsigned int b = (unsigned int)(testRGB.z);
//		static int count = 0;
//		count++;
//		if ((count % 10) == 0) gMediumFont->drawTextF(10,50,STATIC_BLU,STATIC_BLK,"RGB : %d,%d,%d",r,g,b);
//		return ((r & 0xff) << 16) | ((g & 0xff) << 8) | (b & 0xff);
//	}
	CVector lightRGB = CVector(255,255,255);
	if (l->type == TRUCK_LIGHT_HEAD) {
		if (v->specialParts.drivingLightsFlag) {
			lightRGB = CVector(192,192,255);
		} else {
			lightRGB = CVector(255,192,180);
		}
	} else if (l->type == TRUCK_LIGHT_FOG) {
		if (v->specialParts.fogLightsBushBarFlag) {
			lightRGB = CVector(255,255,255);
		} else {
			lightRGB = CVector(255,255,255);
		}
	}
	unsigned int r = (unsigned int)(lightRGB.x);
	unsigned int g = (unsigned int)(lightRGB.y);
	unsigned int b = (unsigned int)(lightRGB.z);
	return ((r & 0xff) << 16) | ((g & 0xff) << 8) | (b & 0xff);
}

void	CEnvLight::renderTruckLight3D(truckLightStruct *l, const CVector &wPos, 
	const CVector &wOrient, const CMatrix &dirmat, 
	const CVehicle *v, int cockpitView) {
	int	i;
	CVector	pos, orient;

	// Compute brightness of light if we were right in front of it
	float brightnessAt0Dist = 0.0f;
	l->bgra = 0;

	if (l->type == TRUCK_LIGHT_HEAD || l->type == TRUCK_LIGHT_FOG) {

		// Headlight or fog light

		if (v == NULL) GTFO("NULL v!");

		// We won't draw unless we have them turned on
		if (v->headlightsOn == 2) {
			// Are we inside this truck?
			if (cockpitView) {

// @FD 4/18/00 We don't have COCKPIT_FULL anymore,
//             so never draw the lights in cockpit view
//
//				// We are in the cockpit of this truck.  Only draw the headlights
//				// if the cockpit bitmap is displayed and we looking out the windshield
//
//				if (viewCockpit == COCKPIT_FULL && virtualViewHeading == 0) {
//					brightnessAt0Dist = 1.0f;
//				}

			} else {
				// Not in this truck's cockpit.  Draw the lights
				brightnessAt0Dist = 1.0f;
			}
		}

	} else if (l->type == TRUCK_LIGHT_BRAKE) {

		// This is a brakelight.  Draw it partially lit with our lights off if we have the
		// brakes on.  Draw it partially lit with our parking lights on or lights on full,
		// if we don't have the brakes  on.  Draw it full if lights on and we have the brakes
		// on.  Don't draw the brakelights in cockpit view

		if (v == NULL) GTFO("NULL v!");

		if (!cockpitView) {
			if (l->initbpos.x != 0.0f) {
				// Rear brakelight
				brightnessAt0Dist = 0.5f;
				if (v->ap.autopilot == 0) {
					if (v->raxle.brake_pct > 0.05f) brightnessAt0Dist += 0.5f;
				} else {
					if (v->raxle.brake_pct > 0.99f) brightnessAt0Dist += 0.5f;
				}
			} else {
				// Center brakelight - only draw if the brakes are on
				if (v->ap.autopilot == 0) {
					if (v->raxle.brake_pct > 0.05f) brightnessAt0Dist = 1.0f;
				} else {
					if (v->raxle.brake_pct > 0.99f) brightnessAt0Dist = 1.0f;
				}
			}
		}

	} else if (l->type == TRUCK_LIGHT_PARKING) {

		// Parking light.  Draw only if we have parking lights on or all lights on

		if (v == NULL) GTFO("NULL v!");

		if (!cockpitView) {
			if (v->headlightsOn > 0) brightnessAt0Dist = 1.0f;
		}

	} else if (l->type == TRUCK_LIGHT_REVERSE) {

		// Reverse light.  Draw only if in reverse

		if (v == NULL) GTFO("NULL v!");

		if (!cockpitView) {
			if (v->xm.gear_ratio[v->xm.gear] < 0.0f) brightnessAt0Dist = 1.0f;
		}

	} else if (l->type < 0) {

		// Non-truck vehicle light.  Draw only in inclement weather or at night

		if (gWeather->wouldLightsShowUp()) {
			brightnessAt0Dist = 1.0f;
		}

	} else {

		// "Other" light.  Draw only if we have our lights turned on

		if (v == NULL) GTFO("NULL v!");

		if (v->headlightsOn > 1) brightnessAt0Dist = 1.0f;

	}

	// Should we draw the thing?
	if (brightnessAt0Dist <= 0.0f) {
		return;
	}

	// See if the light blinks, and if so, if it is currently off
	if (l->msOff > 0) {
		int j = int(gameTime * (1000.0f / 65536.0f)) % (l->msOn + l->msOff);
		if (j >= l->msOn) return;
	}

	// Get eye position
	CVector wEye = g3D->getViewPosition();

	// Get weather
	weatherType weather = gWeather->getWeather();

	// Get detail level
	int detailLevel = v ? v->truckDetail : MEDIUM_DETAIL_CONE;

	// Get number of cone sides
	int numSides = v ? coneSides[v->truckDetail] : coneSides[MEDIUM_DETAIL_CONE];

	// Instance such that the origin is at the center
	// of the light and the z-axis is in line with the light
	if (v == NULL) {

		// Set coordinate origin to center of truck
		g3D->setOrigin(gGround->groundWrapXZ(wPos));

		// Rotate into the truck's reference frame
		if (gameLoopFlag) {
			g3D->instance(dirmat,vzero);
		} else {
			g3D->instance(wOrient,vzero);
		}
	}

	// !KLUDGE! Shift light back a few feet if we're in this truck's cockpit
	float lightZ = l->bpos.z;
	if (cockpitView && l->type == TRUCK_LIGHT_HEAD) {
		lightZ -= 5.0f;
	}

	// Move origin to the center of the light
	pos = l->bpos;
	pos.z = lightZ;
	g3D->translate(pos);

	// Rotate to align the z-axis with the light
	if (l->heading != 0.0f) {
		orient.zero();
		orient.h = l->heading;
		g3D->instance(orient,vzero);
	}
	if (l->pitch != 0.0f) {
		float pitch = -l->pitch;
		if (l->type == TRUCK_LIGHT_HEAD && cockpitView) pitch *= 1.6f;
		orient.zero();
		orient.p = pitch;
		g3D->instance(orient,vzero);
	}

	// Rotate light into view volume
	STVertex r;
	g3D->rotatePoint(&vzero.x,&r);
	if (r.z >= g3D->getFogMax()) {
		if (l->pitch != 0.0f) g3D->instanceRestore();
		if (l->heading != 0.0f) g3D->instanceRestore();
		g3D->translateRestore();
		if (v == NULL) g3D->instanceRestore();
		return;
	}

	// Scale brightness down due to distance from viewer.  This does
	// linear falloff, which I suppose isn't accurate.  It looks OK though
	float brightness = brightnessAt0Dist * (1.0f - r.z / float(gGround->getVisibility() * gGround->groundXZ));
	if (brightness < 0.2f) brightness = 0.2f;

	// If fog, then adjust opacity
//	if (weather == WEATHER_FOGGY || weather == WEATHER_DENSE_FOG || weather == WEATHER_SNOW) {
//		CVector wPosVector = dirmat.xformB2I(l->bpos);
//		wPosVector += wPos;
//		point p;
//		p.x = groundWrapX(int(wPosVector.x * 256.0f));
//		p.y = groundWrapY(int(wPosVector.y * 256.0f));
//		p.z = groundWrapZ(int(wPosVector.z * 256.0f));
//// @AB 1.14.00 - Ground code has changed due to Dreamcast and new 3D engine
////		int f = computeFog(&p);
//		//!FIXME!
//		int f = 0;
//		brightness *= (0xffff - f) / float(0xffff);
//	}

	// Locate our position in the truck's reference frame
	// !SPEED! We can do this faster, can't we, since we are 
	// using the view system's matrix for instancing, anyway??!?
	CVector bEye = dirmat.xformI2B(wEye - wPos);

	// Spin us around to see where we are relative to the light
	CVector lEye = bEye - l->bpos;
	CVector lEyeSpun;
	float sh, ch;
	sinCos(&sh,&ch,l->heading);
	lEyeSpun.x = lEye.x * ch - lEye.z * sh;
	lEyeSpun.y = lEye.y;
	lEyeSpun.z = lEye.z * ch + lEye.x * sh;

	// Compute shading scalar for the source and see if we are behind the light
	float facingMe = lEyeSpun.z / lEyeSpun.approxLength();
	if (facingMe < 0.0f) facingMe = 0.0f;

	// Small kludge to handle wrap-around brake lights
	if ((l->type == TRUCK_LIGHT_BRAKE || l->type == TRUCK_LIGHT_REVERSE) && facingMe < 0.7f) facingMe = 0.7f;
	unsigned int value = (unsigned int)(brightness * facingMe/* * facingMe*/ * 255.0f);
	value = (value << 24) | 0xffffff;

	// Save off bgra for truck light part rendering code
	l->bgra = value;

	// Set additive blending
	g3D->enableBlend();
	g3D->setDestBlend(eBlendOne);
	g3D->setPolyType(POLY_ZREAD);

	// Are we drawing a headlight from the cockpit view?
	float coneRimRadius = l->coneRimRadius;

	// Draw source of light
	if (l->type == TRUCK_LIGHT_HEAD && cockpitView) {
		coneRimRadius *= 2.0f;
	} else {
		if (facingMe > 0.0f && l->radius > 0.0f && l->sourceTexture.name[0] != '\0') {

			SD3DLVertex *v = vList;

			CVector p;
			float rad = l->radius;

			p.x = +rad; p.y = +rad; p.z = 0.0f;
			v->x = p.x;
			v->y = p.y;
			v->z = p.z;
			v->bgra = value;
			v++;
			p.x = -rad;
			v->x = p.x;
			v->y = p.y;
			v->z = p.z;
			v->bgra = value;
			v++;
			p.y = -rad;
			v->x = p.x;
			v->y = p.y;
			v->z = p.z;
			v->bgra = value;
			v++;
			p.x = +rad;
			v->x = p.x;
			v->y = p.y;
			v->z = p.z;
			v->bgra = value;

			// Shove in texture coordinates
			v = vList;

			// Flip if passenger-side
			if ((l->type == TRUCK_LIGHT_HEAD || l->type == TRUCK_LIGHT_BRAKE) && l->initbpos.x > 0.0f) {
				// right
				v->u = 248.0f / 256.0f;
				v->v =   8.0f / 256.0f;
				v++;
				v->u =   8.0f / 256.0f;
				v->v =   8.0f / 256.0f;
				v++;
				v->u =   8.0f / 256.0f;
				v->v = 248.0f / 256.0f;
				v++;
				v->u = 248.0f / 256.0f;
				v->v = 248.0f / 256.0f;
			} else {
				// left
				v->u =   8.0f / 256.0f;
				v->v =   8.0f / 256.0f;
				v++;
				v->u = 248.0f / 256.0f;
				v->v =   8.0f / 256.0f;
				v++;
				v->u = 248.0f / 256.0f;
				v->v = 248.0f / 256.0f;
				v++;
				v->u =   8.0f / 256.0f;
				v->v = 248.0f / 256.0f;
			}

			// Select texture for source
			g3D->texture(&l->sourceTexture);

			// Render
			g3D->polyList(vList,4,pListSource,2);
		}
	}

//@MR 7/19/00 - Fuck the Riva128.   If they can't do additive blend, then
//		we don't give a shit.
//
////@MR 3/2/98 - We really don't need destination blend of one here, so I
////	       won't do it, because it blows up on Riva128, since their
////	       D3D driver is fucked up beyond belief.
//	g3D->setDestBlend(eBlendInvSrcAlpha);

	int drawCone = 0;
	if (l->coneLength > 0.0f && 
	    (l->coneBaseRadius > 0.0f || coneRimRadius > 0.0f) && 
	    l->coneTexture.name[0] != '\0' && 
	    gWeather->wouldLightsShowUp()) {
		drawCone = 1;
		if (l->type == TRUCK_LIGHT_HEAD && v != NULL) {
			if (!v->headlightsOn) drawCone = 0;
		}
	}

	// Check if cone is visible

	if (drawCone && (l->type == TRUCK_LIGHT_HEAD)) {
		CVector	p;
		unsigned char	code,codeAnd,codeOr;

		// Take origin of cone

		codeOr = codeAnd = g3D->returnCodeWithFog(&vzero.x);

		// And 4 corner points

		p.x = l->coneRimRadius;
		p.y = l->coneRimRadius;
		p.z = l->coneLength;
		code = g3D->returnCodeWithFog(&p.x);
		codeAnd &= code;
		codeOr |= code;
		p.x = -p.x;
		code = g3D->returnCodeWithFog(&p.x);
		codeAnd &= code;
		codeOr |= code;
		p.y = -p.y;
		code = g3D->returnCodeWithFog(&p.x);
		codeAnd &= code;
		codeOr |= code;
		p.x = -p.x;
		code = g3D->returnCodeWithFog(&p.x);
		codeAnd &= code;
		codeOr |= code;

		// If the and of all code points is nonzero, we're not visible

		if (codeAnd != 0) {

			// Cone is offscreen

			drawCone = 0;

		} else {

			// Check if we interset the front clipping plane and if so, turn on
			// the front clipper (console only)

			if (codeOr | 0x10) {
				g3D->enableClipping();
			}

		}

	}

	// Draw cone of light, if it exists
	if (drawCone && l->type == TRUCK_LIGHT_HEAD) {

//		// Set color
//		colorStruct c;
//		c.color = -quickColorMapTable[l->coneR/8][l->coneG/8][l->coneB/8];
//		color(&c);

		// Shove in texture coordinates and brightness values
		unsigned int bvalue = (unsigned int)(brightness * 0.02f * 255.0f);
		unsigned int rvalue = (unsigned int)(brightness * 0.00f * 255.0f);
		unsigned int rgbvalue = getLightBGR(l,v);
		bvalue = (bvalue << 24) | rgbvalue;
		rvalue = (rvalue << 24) | rgbvalue;

		// Compute a random "hash" value.  This value should always 
		// compute to the same thing if the camera and the truck don't 
		// move, so the "dust" shouldn't move.  When the camera or 
		// truck moves, we get different dust...
		float r = wPos.x + wPos.y + wPos.z + lEyeSpun.x + lEyeSpun.y + lEyeSpun.z;
		float randU = float(int(r * 493) & 65535) * (1.0f / 65535.0f);
//		float randU = fRand(0.0F,1.0F);

		// Rotate points
		for (i = 0; i < numSides; i++) {
			SD3DLVertex *vB = &vList[i];
			SD3DLVertex *vR = &vList[i+numSides];

			float s = sinListCone[detailLevel][i];
			float c = cosListCone[detailLevel][i];

			vB->x = c * l->coneBaseRadius * 0.5f;
			vB->y = s * l->coneBaseRadius * 0.5f;
			vB->z = 0.0f;
			vB->bgra = bvalue;
			vB->spec = 0;
			vB->u = randU + (float)i / (float)numSides;
			vB->v = 0.0F;

			vR->x = c * coneRimRadius;
			vR->y = s * coneRimRadius;
			vR->z = l->coneLength;
			vR->bgra = rvalue;
			vR->spec = 0;
			vR->u = vB->u;
			vR->v = 1.0F;
		}

//		// Compute some random "hash" values.  These values should always compute
//		// to the same thing if the camera and the truck don't move, so
//		// the "dust" shouldn't move.  When the camera or truck moves, we get different dust...
//		float r = wPos.x + wPos.y + wPos.z + lEyeSpun.x + lEyeSpun.y + lEyeSpun.z;
//		float randVal1 = float(int(r * 493) & 65535) * (1.0f / 65535.0f);
//		float randVal2 = float(int(r * 581) & 65535) * (1.0f / 65535.0f);
//
//		// Set up the UVs
//		setupConeVertexListUVs(vList,numSides,l->coneBaseRadius,coneRimRadius,randVal1,randVal2);

		// Select texture for cone
		g3D->texture(&l->coneTexture);

		// Render
		g3D->setTextureClamp(0,0);
		g3D->polyList(vList,numSides * 2,pListCone[detailLevel],numSides * 2 * 2);
	}

	// Draw flare
	if (facingMe > 0.0f && (l->type == TRUCK_LIGHT_HEAD || l->type == TRUCK_LIGHT_FOG)) {
		float radius;
		if (l->type == TRUCK_LIGHT_HEAD) {
			radius = 2.5;
		} else {
			radius = 1.2;
		}
		g3D->setDestBlend(eBlendOne);
		unsigned int value = (unsigned int)(brightness * facingMe * facingMe * facingMe * facingMe * facingMe * 255.0f);
		value = (value << 24) | getLightBGR(l,v);
		drawFlarePolygon(&v->wOrient,brightness * facingMe * radius,value);
	}

	// Restore instance stack
	if (l->pitch != 0.0f) g3D->instanceRestore();
	if (l->heading != 0.0f) g3D->instanceRestore();
	g3D->translateRestore();
	if (v == NULL) g3D->instanceRestore();

	// Turn off blending
	g3D->disableBlend();
	g3D->setDestBlend(0);
	g3D->setPolyType(POLY_ZBUFFER);

}

/*

	CEnvLight::setupConeSinCosLists

*/

void	CEnvLight::setupConeSinCosLists(float *sinList, float *cosList, int numSides) {
	int	i;

	// Select starting angle so we have a flat top
	const float angleStep = 2.0f * PI / float(numSides);
	float angle = float(2 + (numSides & 1)) * PI * 0.5f;

	// Get each angle
	for (i = 0; i < numSides; i++) {
		sinList[i] = sin(angle);
		cosList[i] = cos(angle);
		angle += angleStep;
	}

}

///*
//
//	CEnvLight::setupConeVertexListUVs
//
//*/
//
//void	CEnvLight::setupConeVertexListUVs(SD3DLVertex *vList, int numSides, 
//	float baseRadius, float rimRadius, float rand1, float rand2) {
//	int	i;
//
//	// Set up each side
//	int prev = numSides - 1;
//
//	for (i = 0; i < numSides; i++) {
//		const float BORDER = 4.0f;      // number of 256x256 texels to leave as a border
//		const float FAN_RANGE = 64.0f;  // texY distance
//
//		// Shove in texture coordinates
//		const float oneOver256 = 1.0f / 256.0f;
//
//		vList[i].u = BORDER * oneOver256;
//		vList[i].v = (FAN_RANGE + BORDER + (rand1 * (256.0f - (FAN_RANGE + BORDER) * 2.0f))) * oneOver256;
//
//		vList[prev].u = vList[i].u;
//		vList[prev].v = vList[i].v + FAN_RANGE * baseRadius * 0.5f / rimRadius * oneOver256;
//
//		vList[i+numSides].u = (256.0f - BORDER) * oneOver256;
//		vList[i+numSides].v = vList[i].v - (rand2 * FAN_RANGE) * oneOver256;
//
//		vList[prev+numSides].u = vList[i+numSides].u;
//		vList[prev+numSides].v = vList[i+numSides].v + FAN_RANGE * oneOver256;
//
//		prev = i;
//	}
//
//}

/*

	CEnvLight::setupConePolyList

*/

void	CEnvLight::setupConePolyList(unsigned short *pList, int numSides) {
	int	i;

	// Set up each side
	int prev = numSides - 1;

	for (i = 0; i < numSides; i++) {

		// Make faces
		unsigned short *inf = &pList[i*6];
		unsigned short *outf = &pList[(i+numSides)*6];

		// Inside faces
		inf[0] = i;
		inf[1] = i+numSides;
		inf[2] = prev+numSides;
		inf[3] = i;
		inf[4] = prev+numSides;
		inf[5] = prev;

		// Outside faces
		outf[0] = prev;
		outf[1] = prev+numSides;
		outf[2] = i+numSides;
		outf[3] = prev;
		outf[4] = i+numSides;
		outf[5] = i;

		prev = i;
	}

}

/*

	CEnvLight::renderTruckLights3D

*/

void	CEnvLight::renderTruckLights3D(CVehicle *v) {
	int	i;

	// Are we in the cockpit of this truck?
	int cockpitView = 0;
	if (gView->vehicleCamera == v && gView->viewmode == VIEW_COCKPIT) {
		cockpitView = 1;
	}

	// See if we are completely below water and this is the
	// reflection pass
	float htAboveWater = v->crashradius + 999.0f;
	if (groundMirrorFlag) {
		htAboveWater = v->wPos.y - (getWaterLevel() / 256.0f);
		if (htAboveWater < -v->crashradius) return;
	}

	// @AB - GOOD SPEEDUP! Instance only ONCE for this truck

	// Set coordinate origin to center of truck
	g3D->setOrigin(gGround->groundWrapXZ(v->wPos));

	// Rotate into the truck's reference frame
	if (gameLoopFlag) {
		g3D->instance(v->dirmatrix,vzero);
	} else {
		g3D->instance(v->wOrient,vzero);
	}

	// Get bank to rotate light flares only ONCE for this truck
	STVertex r;
	g3D->rotatePoint(&vzero.x,&r);
	if (r.code != 0) {
		r.x2d = 0.0F;
		r.y2d = 0.0F;
	}
	flareBank = getFlareBank(r.x2d,r.y2d);

	// Draw all lights on this truck
	for (i = 0 ; i < v->numLights ; ++i) {

		truckLightStruct *l = &v->lightList[i];

		#ifdef WINCE
		if (v->wasVisible == 0) continue;
		//!KLUDGE! Cone is obscuring glare on PVR chip
		l->coneLength = 0.0F;
		#endif

		// See if this truck wasn't visible this frame and if this light has a cone
		if (v->wasVisible == 0 && 
		    !(l->coneLength > 0.0f && 
		    (l->coneBaseRadius > 0.0f || l->coneRimRadius > 0.0f) && 
		    l->coneTexture.name[0] != '\0')) continue;

		// See if this light is below water and we are in the reflection pass
		if (htAboveWater < v->crashradius) {
			CVector iLpos = v->dirmatrix.xformB2I(l->bpos);
			if (iLpos.y < -htAboveWater) continue;
		}

		// Draw this light
		renderTruckLight3D(l,v->wPos,v->wOrient,v->dirmatrix,v,cockpitView);
	}

	// Restore instance stack
	g3D->instanceRestore();

}

/*

	CEnvLight::renderAllTruckLights3D

*/

void	CEnvLight::renderAllTruckLights3D() {
	int	i;

	// Only draw lights in hardware
//	if (APImode == 0) return;

	// Make sure lights are turned on
	if (gHeadlightFlag == 0) return;

	// Draw the lights on each truck
	for (i = 0 ; i < gSit->vehicleCount ; ++i) {

		CVehicle *v = &gSit->vehicleList[i];

// @AB 2.22.00 - This causes the light cones to just vanish suddenly
// @AB 7.13.00 - I added a smarter check in renderTruckLights3D()
//		if (v->wasVisible == 0) continue;

		renderTruckLights3D(v);

//		// Draw lights on the helicopter for this truck.
//		if (v->heliTimer > 0.0f && dactylMode != DACTYL_VALUE) {
//
//			CVector pos;
//			pos.x = v->wPosHeli.x;
//			pos.y = v->wPosHeli.y + 12.0f;
//			pos.z = v->wPosHeli.z;
//
//			// Generate a matrix for the heli
//			CVector orient;
//			orient.zero();
//			orient.h = v->psiHeli;
//			CMatrix dirmat;
//			dirmat.genMatrix(orient);
//
//			// Draw the search light
//			renderTruckLight3D(&heliSearchLight,pos,orient,dirmat,NULL,0);
//		}
	}

	// !TEST! Draw a big light on the front of the train engines
	for (i = 0; i < gDisplayList->getCount(); i++) {

		// Make sure this display object is a train car
//		if (gDisplayList->getObject(i)->type != DISPLAY_OBJECT) continue;
		CBox *b = gDisplayList->getObject(i)->object;
		if (b == NULL) continue;
		if (b->boxType != BOX_TRAIN) continue;

		// Is it the engine?
		if (b->trainFlags & 1) {
			renderTruckLight3D(&trainHeadLight,b->wPos,b->wOrient,b->dirmatrix,NULL,0);
		}

		// Is it the caboose?
		if (b->trainFlags & 2) {
			// Position the tail light according to the size of
			// the train car
			trainTailLight.initbpos.y = (b->sc[7].pt.y + b->sc[8].pt.y) / 2.0f + 3.0f;
			trainTailLight.initbpos.z = (b->sc[5].pt.z + b->sc[6].pt.z + b->sc[7].pt.z + b->sc[8].pt.z) / 4.0f;
			trainTailLight.bpos = trainTailLight.initbpos;

			// Draw the tail light
			renderTruckLight3D(&trainTailLight,b->wPos,b->wOrient,b->dirmatrix,NULL,0);
		}
	}

	// Draw lights on the blimp
	if (blimpExists()) {

		// Generate a matrix for the blimp
		CMatrix dirmat;
		dirmat.genMatrix(gBlimp->orient);

		renderTruckLight3D(&blimpLeftLight,gBlimp->pos,gBlimp->orient,dirmat,NULL,0);
		renderTruckLight3D(&blimpRightLight,gBlimp->pos,gBlimp->orient,dirmat,NULL,0);
		renderTruckLight3D(&blimpTailLight,gBlimp->pos,gBlimp->orient,dirmat,NULL,0);
	}

}

/*

	CEnvLight::drawAllTruckLights2D

*/

void	CEnvLight::drawAllTruckLights2D() {
	// This is a placeholder. Right now there's no 2D stuff for the truck lights
}

/*

	processTruckLight

*/

static void	processTruckLight(truckLightStruct &l) {

	// Check if light rotates
	if (l.headingSpinSpeed == 0.0f) return;

	// Figure out if the light is bent out of shape, then
	// don't make it rotate at a smooth speed
	float jerk = rand() * fabs(l.pitch - l.initPitch) / (10*PI/180) / RAND_MAX;
	if (jerk > 2.0f) jerk = 2.0f;
	if (jerk < -2.0f) jerk = -2.0f;

	l.heading = wrap2Pi(l.heading + l.headingSpinSpeed * float(deltaT) / 65536.0f);

}

/*

	CEnvLight::processTruckLights

*/

void	CEnvLight::processTruckLights(CVehicle *v) {

	// Spin all the lights for this truck
	for (int j = 0 ; j < v->numLights ; ++j) {
		processTruckLight(v->lightList[j]);
	}

	if (simmode == 0 && kludgeVectorPtr != NULL) {
		CVector d(0,0,0);
		float step = 0.005f;
		if (keyset[KEY_LSHIFT]) step *= 2.0f;
		if (keyset[KEY_LCTRL]) step *= 5.0f;
		if (keyset[KEY_M]) { d.z -= step; keyset[KEY_M] = 0; }
		if (keyset[KEY_I]) { d.z += step; keyset[KEY_I] = 0; }
		if (keyset[KEY_J]) { d.x -= step; keyset[KEY_J] = 0; }
		if (keyset[KEY_K]) { d.x += step; keyset[KEY_K] = 0; }
		if (keyset[KEY_N]) { d.y -= step; keyset[KEY_N] = 0; }
		if (keyset[KEY_U]) { d.y += step; keyset[KEY_U] = 0; }
		kludgeVectorPtr->x += d.x;
		kludgeVectorPtr->y += d.y;
		kludgeVectorPtr->z += d.z;
	}

}

/*

	CEnvLight::processAllTruckLights

*/

void	CEnvLight::processAllTruckLights() {

	// Make all the spinning lights go around

	for (int i = 0 ; i < gSit->vehicleCount ; ++i) {
		processTruckLights(&gSit->vehicleList[i]);
	}

	processTruckLight(trainHeadLight);
	processTruckLight(trainTailLight);
	processTruckLight(blimpLeftLight);
	processTruckLight(blimpRightLight);
	processTruckLight(blimpTailLight);

}
