/*

BOX.CPP - Simple box definition file

Revision History:

02/28/98	MR/GS	Initial version
02/07/99	AB	Metal Crush 3

*/

#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <math.h>

#include "global.h"
#include "main.h"
#include "sim.h"
#include "simmath.h"
#include "2d.h"
#include "game.h"
#include "matrix.h"
#include "displist.h"
//#include "replay.h"
#include "trucksfx.h"
#include "editor.h"
#include "level.h"
#include "envlgt.h"
#include "trstream.h"

/////////////////////////////////////////////////////////////////////////////
//
// Externals
//
/////////////////////////////////////////////////////////////////////////////

extern int	showCheckpointBoxFlag;
extern int	detailLevel;

/////////////////////////////////////////////////////////////////////////////
//
// Globals
//
/////////////////////////////////////////////////////////////////////////////

int	showObjectBoundingBoxes;

// NOTE: This list should match the boxType enum list!!

char	*boxTypeList[] = {
	"Default",
	"Sign",
	"Barricade",
	"Tree (Not used)",
	"Cone",
	"Vehicle (Not used)",
	"Checkpoint (Non-collide)",
	"Non-collide",
	"Non-collide facing",
	"Tree2 (Not used)",
	"Train",
	"Checkpoint post (Not used)",
	"Tree3",
	"Flying Object",
	"Treasure"
};

char	*boxFlagList[] = {	
	"Move",
	"Flatten",
	"Destroy",
	"Crush"	
};

char	*boxPriorityList[] = {
	"Sparse",
	"Normal",
	"Complex"
};

/////////////////////////////////////////////////////////////////////////////
//
// CBox base class
//
/////////////////////////////////////////////////////////////////////////////

CBox::CBox() {
	sc = boxScrapePoints;
	simulate = 0;
        simulate1 = 0;
	wPos.zero();
	wOrient.zero();
	size.zero();
	bMax.zero();
	bMin.zero();
//	bBox.empty();
	mass = 0.0;
	crashradius = 0.0;
	crashforce.zero();
	crashmom.zero();
	crushpct = 0.0;
	ivel.zero();
	bvel.zero();
	p = 0.0;
	q = 0.0;
	r = 0.0;
	sh = 0.0,ch = 0.0;
	staticName[0] = '\0';
	groundBoxFlag = 0;
//	activeFlag = 0;
	boxType = 0;
//	boxFlags = 0;
	priority = 0;
	number = 0;
#ifndef WINCE
	soundEffectWavName[0] = '\0';
	continuousWavName[0] = '\0';
#endif
//	minX = 0,minY = 0,minZ = 0;
//	maxX = 0,maxY = 0,maxZ = 0;
	velocity.zero();
	trainFlags = 0;
	parent = NULL;
	bodyToParentXForm.identity();
	childBoxCount = 0;
	childLightCount = 0;
	model = 0;
	currentFrame = 0.0;
	timePerFrame = 1.0 / 30.0;
	opacity = 1.0F;
	castShadowOnMe = 0;
}

CBox::~CBox() {
	// CVehicle has a destructor, so we define one for CBox as well
}

//void	CBox::forceSummation() {}
//void	CBox::momentSum() {}
//void	CBox::acceleration() {}
//void	CBox::velocity() {}
//void	CBox::positionSet() {}
//void	CBox::scrapeHandling() {}
//void	CBox::orientation() {}
//void	CBox::aeroForce() {}
//void	CBox::aeroMom() {}
//void	CBox::boxIntersect(CVector &p1,CVector &p2,CBox &b) {}

/////////////////////////////////////////////////////////////////////////////
//
// Sim list / display list routines
//
/////////////////////////////////////////////////////////////////////////////

int	CBox::simListTrivialReject(CBox *b) {
	// do nothing for now
	return 0;
}

void	CBox::addToDisplayList() {
//	point	pos, orient, max, min;

	// Check for MTM2 invisible box

	if (staticName[0] == 0 && gEditor->off() && levelType != 4 && showObjectBoundingBoxes == 0 && groundBoxFlag == 0) {
		return;
	}

	// Check for checkpoint box

	if (boxType == BOX_CHECKPOINT) {

		// Don't show these in drag, please!

//		if (raceModeFlag == TRACK_DRAG) return;

		//!KLUDGE! Sometimes the raceModeFlag in replay is
		//	   set to zero.  Sheesh!

		if (raceModeFlag == 0) return;

		// Don't show checkpoint boxes in MTM2

		if (gEditor->off() && levelType != 4) return;

		// Don't show if showCheckpointBoxFlag is off

		if (showCheckpointBoxFlag == 0) {
			return;
//			if (toupper(staticName[3]) == 'O') return;
		}
	}

	// Check priority

	if (priority > detailLevel) return;

	// Add to display list

	gDisplayList->addObject(this);

}

/////////////////////////////////////////////////////////////////////////////
//
// Load/save routines
//
/////////////////////////////////////////////////////////////////////////////

void	CBox::loadStatic() {
	// Boxes don't have any attributes
}

void	CBox::saveStatic() {
	// Boxes don't have any attributes
}

void	CBox::loadDynamic(CInStream &file) {
	char	text[80];

	/* Skip separator */

	file.skipLine();

	/* Read in position */

	file.skipLine();
	if (file.scanf("%f,%f,%f\n",&wPos.x,&wPos.y,&wPos.z) != 3) {
corrupt:
		GTFO("Box %d corrupt", number);
	}

	/* Read in orientation */

	file.skipLine();
	if (file.scanf("%f,%f,%f\n",&wOrient.p,&wOrient.b,&wOrient.h) != 3) {
		goto corrupt;
	}

	/* Reset ground box flag, so we don't write this one out */

	groundBoxFlag = 0;

	/* Read in dimensions */

	file.getLine(text, sizeof(text));
	if (stricmp(text,"model") == 0) {
		file.getLine(staticName, sizeof(staticName));
		/* Note that setupBox will compute l,w,h of model */
	} else {
		if (file.scanf("%f,%f,%f\n",&size.z,&size.x,&size.y) != 3) {
			goto corrupt;
		}
		staticName[0] = 0;
	}

	/* Read in mass */

	file.skipLine();
	if (file.scanf("%f\n",&mass) != 1) {
		goto corrupt;
	}

	/* Read in bvel */

	file.skipLine();
	if (file.scanf("%f,%f,%f\n",&bvel.x,&bvel.y,&bvel.z) != 3) {
		goto corrupt;
	}

	//!TEST! Save velocity

	velocity = bvel;

	/* Read in p,q,r */

	file.skipLine();
	if (file.scanf("%f,%f,%f\n",&p,&q,&r) != 3) {
		goto corrupt;
	}

	/* Check for additional info */

	if (file.peek() == '!')
	{
		int	boxFlags = 0;
		file.skipLine();
		file.scanf("%d,%d\n",&boxType,&boxFlags);
	} else
	{
		boxType = BOX_DEFAULT;
//		boxFlags = 0;
	}

	/* Check for the priority level */

	if (file.peek() == 'p') {
		file.skipLine();
		file.scanf("%d\n",&priority);
	} else {
		// This box doesn't have a priority.  We will assume that
		// it is essential to the database

		priority = 0;
	}

	/* Check for sound effect entries */

	if (file.peek() == '@')
	{
		file.skipLine();

		file.getLine(text, sizeof(text));
		#ifndef WINCE
		if (stricmp(text,"NULL.WAV") != 0)
		{
			if (strlen(text) >= sizeof(soundEffectWavName)) {
				GTFO("Sound effect wav name %s is too long!", text);
			}
			strcpy(soundEffectWavName,text);
		} else
		{
			soundEffectWavName[0] = 0;
		}
		#endif // WINCE

		file.getLine(text, sizeof(text));
		#ifndef WINCE
		if (stricmp(text,"NULL.WAV") != 0)
		{
			if (strlen(text) >= sizeof(soundEffectWavName)) {
				GTFO("Continuous wav name %s is too long!", text);
			}
			strcpy(continuousWavName,text);
		} else
		{
			continuousWavName[0] = 0;
		}
		#endif // WINCE

		if (gSit->fileVersion < 6) {
			int dummy;
			file.scanf("%d,%d\n",&dummy,&dummy);
		}
	} else
	{
		#ifndef WINCE
		continuousWavName[0] = 0;
		soundEffectWavName[0] = 0;
		#endif // WINCE
	}

	/* Check for parent */

	if (file.peek() == '#') {
		file.skipLine();
		int i;
		file.scanf("%d\n",&i);
		parent = (i >= 1 && i <= gSit->boxCount) ? &gSit->boxList[i - 1] : NULL;
	} else {
		parent = NULL;
	}

	/* Check for time per frame */

	if (file.peek() == '$') {
		file.skipLine();
		float t;
		file.scanf("%f\n",&t);
		timePerFrame = (t > 0.0) ? t : (1.0 / 30.0);
	} else {
		timePerFrame = 1.0 / 30.0;
	}

	/* Check for cast shadow flag */

	if (file.peek() == '%') {
		file.skipLine();
		file.scanf("%d\n",&castShadowOnMe);
	} else {
		castShadowOnMe = 0;
	}

	/* Queue up continuous sound effects */

#ifndef WINCE
	if (continuousWavName[0] != '\0')
	{
		//addContinuousSoundEffect(continuousWavName, wPos.x, wPos.y, wPos.z, 1.0);
		//gSound->addContinuousSoundEffect(continuousWavName, wPos, 1.0);
		gSound->addTrackedContinuousSoundEffect(continuousWavName, &wPos, &velocity, 1.0);
	}
#endif // WINCE

	// Check for adding in a train

	if (boxType == BOX_TRAIN) {
		if (gSit->trainCount >= MAX_TRAINS) {
			GTFO("Too many trains");
		}
		gSit->trainList[gSit->trainCount] = this;
		gSit->trainCount++;
	}

}

void	CBox::saveDynamic(COutStream &file) {
#ifndef WINCE
	int	j;
	char	text[80];
	char	separator[80];

	/* Write separator */

	sprintf(text,"Box %d of %d",number + 1,gSit->boxCount);
	for (j = 0; j < (40 - strlen(text)) - 1; j++) separator[j] = '-';
	separator[j] = '\0';
	file.printf("%s %s\n",text,separator);

	/* Write position */

	writeSitComment(file, "wPos");
	file.printf("%g,%g,%g\n",wPos.x,wPos.y,wPos.z);

	/* Write orientation */

	writeSitComment(file, "wOrient");
	file.printf("%g,%g,%g\n",wOrient.p,wOrient.b,wOrient.h);

	/* Write dimensions, or the model name */

	if (staticName[0] == 0) {
		writeSitComment(file, "length,width,height");
		file.printf("%g,%g,%g\n",size.z,size.x,size.y);
	} else {
		file.printf("model\n"); // need this exact text, can't abbreviate
		file.printf("%s\n",staticName);
	}

	/* Write mass */

	writeSitComment(file, "mass");
	file.printf("%g\n",mass);

	//!TEST! If we have a train, shove back out the velocity

	if (boxType == BOX_TRAIN) {
		bvel = velocity;
	}

	/* Write bvel */

	writeSitComment(file, "bvel");
	file.printf("%g,%g,%g\n",bvel.x,bvel.y,bvel.z);

	/* Write in p,q,r */

	writeSitComment(file, "p,q,r");
	file.printf("%g,%g,%g\n",p,q,r);

	/* Write type, flags */

	writeSitComment(file, "!type,flags");
	int	boxFlags = 0;
	file.printf("%d,%d\n",boxType,boxFlags);

	/* Write the priority level */

	writeSitComment(file, "priority");
	file.printf("%d\n",priority);

	/* Write sound effect info */

	writeSitComment(file, "@sound effect entries");
	file.printf("%s\n",soundEffectWavName);
	file.printf("%s\n",continuousWavName);

	/* Write parent */

	writeSitComment(file, "#parent");
	file.printf("%d\n",parent ? (parent->number + 1) : 0);

	/* Write time per frame */

	writeSitComment(file, "$timePerFrame");
	file.printf("%g\n",timePerFrame);

	/* Write cast shadow flag */

	writeSitComment(file, "%castShadowOnMe");
	file.printf("%d\n",castShadowOnMe);
#endif // WINCE
}

/////////////////////////////////////////////////////////////////////////////
//
// Relationship to parent routines
//
/////////////////////////////////////////////////////////////////////////////

// Compute my position/orientation in my parent's body space, according to 
// my current world position/orientation and my parent's current world 
// position/orientation

void	CBox::computeBodyToParent() {

	// Make sure I have a parent

	if (parent == NULL) return;

	// Generate matrix which transforms points from my body space to 
	// world coordinate space

	CXForm	bodyToWorld;
	bodyToWorld.setupLocalToParent(wPos,wOrient);

	// Generate a matrix which transforms points from world space to my 
	// parent's local coordinate space

	CXForm	worldToParent;
	worldToParent.setupParentToLocal(parent->wPos,parent->wOrient);

	// Concatonate to generate a matrix which transforms points from my 
	// coordinate space to my parent's coordinate space

	bodyToParentXForm = bodyToWorld * worldToParent;

}

// Recompute my world position/orientation from my parent's world 
// position/orientation, and my relative position/orientation within my 
// parent's reference frame

void	CBox::positionRelativeToParent() {

	// Make sure I have a parent

	if (parent == NULL) return;

	// Generate a matrix which transforms points from my parent's body 
	// space to world space

	CXForm	parentToWorld;
	parentToWorld.setupLocalToParent(parent->wPos,parent->wOrient);

	// Concatonate with my body->parent space to generate my new 
	// body->world matrix

	CXForm bodyToWorld = bodyToParentXForm * parentToWorld;

	// Extract Euler angles and position

	wPos = bodyToWorld.extractPos_L2P();
	wOrient = bodyToWorld.extractPBH_L2P();
	wOrient.p = wrap2Pi(wOrient.p);
	wOrient.b = wrap2Pi(wOrient.b);
	wOrient.h = wrap2Pi(wOrient.h);

	// I moved.  Now reposition my children

	positionMyChildren();

}

// Search for all my children and reposition them after I move

void	CBox::positionMyChildren() {
	int	i;

	// In the editor, let's ALWAYS only use the parent links,
	// since we may be adding and removing links

	if (gEditor->on()) {
		CBox *b = &gSit->boxList[0];

		for (i = 0; i < gSit->boxCount; i++, b++) {
			if (b->parent == this) {
				b->positionRelativeToParent();
			}
		}

		envLightStruct *l;

		for (i = 0; i < gEnvLight->getCount(); i++) {
			l = gEnvLight->getLight(i);
			if (l->parent == this) {
				gEnvLight->positionRelativeToParent(l);
			}
		}
		return;
	}

	// Position my children boxes

	for (i = 0; i < childBoxCount; i++) {
		childBoxList[i]->positionRelativeToParent();
	}

	// Position my lights

	for (i = 0; i < childLightCount; i++) {
		gEnvLight->positionRelativeToParent(childLightList[i]);
	}

}

// Search for all children and re-link them without me (I am being deleted)

void	CBox::relinkAllChildren() {
	int	i;

	CBox *b = &gSit->boxList[0];

	for (i = 0; i < gSit->boxCount; i++, b++) {
		if (b->parent) {
			if (b->parent == this) {
				b->parent = NULL;
			} else if (b->parent->number > number) {
				b->parent = &gSit->boxList[b->parent->number - 1];
			}
		}
	}

	envLightStruct *l;

	for (i = 0; i < gEnvLight->getCount(); i++) {
		l = gEnvLight->getLight(i);
		if (l->parent) {
			if (l->parent == this) {
				l->parent = NULL;
			} else if (l->parent->number > number) {
				l->parent = &gSit->boxList[l->parent->number - 1];
			}
		}
	}

}

/////////////////////////////////////////////////////////////////////////////
//
// Useful routines
//
/////////////////////////////////////////////////////////////////////////////

// Check if the point is inside the box

int	CBox::contains(const CVector &point) {

	int result = 0;

	// Rotate the point into the body space of the box.

	CVector bp = xformi2b(&(point - wPos), &dirmatrix);

	if ((bp.x >= bMin.x) &&
	    (bp.y >= bMin.y) &&
	    (bp.z >= bMin.z) &&
	    (bp.x <= bMax.x) &&
	    (bp.y <= bMax.y) &&
	    (bp.z <= bMax.z))
	{
		result = 1;
	}

	return result;
}
