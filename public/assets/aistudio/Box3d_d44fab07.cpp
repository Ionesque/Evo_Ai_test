/*

BOX3D.CPP - 3D box class

Revision History:

03/24/98	FD	Initial version in DMODEL.CPP
06/18/98	MR	Moved to own file
09/01/99	AB	Updated to share with other projects

*/

#include <assert.h>
#include <stdio.h>
#include <string.h>
#include <stdlib.h>
#include <math.h>

#include "global.h"
#include "box3d.h"
#include "vector.h"
#include "engine.h"
#include "64bit.h"

extern	int zoom;

//---------------------------------------------------------------------------
// swap
//
// swap two things
#ifndef USE_CPP_SWAP
	template <class T>
	inline void swap(T &a, T &b) {
		T c(a);
		a = b;
		b = c;
	}
#endif

/////////////////////////////////////////////////////////////////////////////
//
// CBox3D out-of line members
//
/////////////////////////////////////////////////////////////////////////////

//---------------------------------------------------------------------------
// CBox3D::add
//
// Ensure that the bounding box contains the point by expanding it,
// if necessary

void CBox3D::add(const CVector &p) {
	if (p.x < min.x) min.x = p.x;
	if (p.x > max.x) max.x = p.x;
	if (p.y < min.y) min.y = p.y;
	if (p.y > max.y) max.y = p.y;
	if (p.z < min.z) min.z = p.z;
	if (p.z > max.z) max.z = p.z;
}

//---------------------------------------------------------------------------
// CBox3D::corner
//
// Return 3D corner point 0..7.

CVector CBox3D::corner(int n) const {
	assert(n >= 0); assert(n < 8);
	CVector r;
	r.x = (n & 1) ? max.x : min.x;
	r.y = (n & 2) ? max.y : min.y;
	r.z = (n & 4) ? max.z : min.z;
	return r;
}

/*

	CBox3D::isShadowVis - Check if shadow is visible on main camera

*/

//int	CBox3D::isShadowVis() const {
//	int	i;
//	int	xmin,xmax;
//	int	ymin,ymax;
//	const vertexStruct	*r;
//
//	// Make sure we have a fixed light that we're rendering into
//
//	if (gCurrentFixedLight == 0) return(1);
//
//	// Get pointer to vertex list
//
//	vertexStruct	*vList = gDR->vertexList;
//
//	// Set initial 2D min and max coordinates for the object
//
//	xmin = screenCenterX + screenSizeX;
//	xmax = screenCenterX - screenSizeX;
//	ymin = screenCenterY - screenSizeY;
//	ymax = screenCenterY + screenSizeY;
//
//	// Go through the vertex list, and find the min and max 2D coordinates
//	// of the bounding box that we just rotated.
//
//	for (i = 0; i < 8; i++) {
//		r = &vList[i];
//		if (r->x2d & 0x80000000) {
//			int	x2,y2;
//
//			// Check if we can project an X or Y coord
//
//			if ((r->x > -r->z) && (r->x < r->z)) {
//				x2 = IMULIDIV(r->x,screenSizeX,r->z) + screenCenterX;
//				if (x2 > xmax) xmax = x2;
//				if (x2 < xmin) xmin = x2;
//			}
//
//			if ((r->y > -r->z) && (r->y < r->z)) {
//				y2 = IMULIDIV(r->y,screenSizeY,r->z) + screenCenterY;
//				if (y2 > ymax) ymax = y2;
//				if (y2 < ymin) ymin = y2;
//			}
//
//			if (r->x >= r->z) xmax = screenSizeX + screenCenterX;
//			if (r->x <= -r->z) xmin = -screenSizeX + screenCenterX;
//			if (r->y >= r->z) ymin = screenSizeY + screenCenterY;
//			if (r->y <= -r->z) ymax = -screenSizeY + screenCenterY;
//
//		} else {
//			if (xmin > r->x2d) xmin = r->x2d;
//			if (xmax < r->x2d) xmax = r->x2d;
//			if (ymin > r->y2d) ymin = r->y2d;
//			if (ymax < r->y2d) ymax = r->y2d;
//		}
//
//	}
//
//	// Remove subpixel coordinates
//
//	xmin = xmin >> 16;
//	xmax = xmax >> 16;
//	ymin = ymin >> 16;
//	ymax = ymax >> 16;
//
//	// Fill in coordinates
//
//	SBoundingBox	boundingBox;
//	boundingBox.xmin = xmin;
//	boundingBox.xmax = xmax;
//	boundingBox.ymin = ymin;
//	boundingBox.ymax = ymax;
//
//	return(gCurrentFixedLight->isShadowVisible(&boundingBox));
//
//}

//---------------------------------------------------------------------------
// CBox3D::isVis
//
// Return 0 if box is completely hidden, nonzero otherwise
//
// If object is fully onscreen, turn off the clipper

//extern point	globalOrgin;
//extern CDemonCamera	camera;
//
//int CBox3D::isVis(int dontUseShadowVis) const {
////@MR 6/14/99 - Make display list not add stuff that is too far away
////	// Check if we're too far away
////	if (gCurrentCamera != 0) {
////		CVector	gpos;
////		gpos.cvtFromPoint(&globalOrgin);
////		CVector	vpos = gDR->getViewPositionV();
////		CVector	delta = vpos - gpos;
////		if (delta.approxLength() + radius() > gCurrentCamera->falloff) {
////			return(0);
////		}
////	}
//	int	r = isReallyVis();
//	//!KLUDGE! Sphere is off screen, assume shadow is too
//	if (r == -1) return(0);
//	if (r != 0) {
//		if (gDR->getShadowMode() == 0) {
//			CVector	gpos,cpos;
//			cpos = center();
//			gpos.cvtFromPoint(&globalOrgin);
//			// Rotate the point
//			vertexStruct	v;
//			gDR->rotateIntoPoint(&v,&cpos);
//			gpos += cpos;
//			if (gCurrentCamera != 0) {
//				camera.setFogValue(&gpos,&v);
//				if (::fogValue > 65000) return(0);
//			} else {
//				::fogValue = 0;
//			}
//		} else {
//			// Check if shadow cast by this is on screen
//			if (dontUseShadowVis == 0) {
//				if (isShadowVis() == 0) return(0);
//			}
//		}
//		return(1);
//	}
//	return(0);
//}

//int CBox3D::isReallyVis() const {
//	int	code = 0xff;
//	int	needToClip = 0;
//
////	// Check if radius around object is visible
////
////	{
////		CVector	cntr = center();
////		float	rad = radius();
////		gDR->rotatePoint(0,&cntr);
////		vertexStruct *v = &gDR->vertexList[0];
////		int	irad,radX,radY;
////		_asm {
////			fld	rad
////			fld	k256
////			fmul
////			fistp	irad;
////		}
////		radX = IMULIDIV(irad,65536,gDR->getAspectX());
////		radY = IMULIDIV(irad,65536,gDR->getAspectY());
////		if (v->z > irad) {
////			if (v->x - radX > v->z) return(-1);
////			if (v->x + radX < -v->z) return(-1);
////			if (v->y - radY > v->z) return(-1);
////			if (v->y + radY < -v->z) return(-1);
////		} else {
////			if (v->z < -irad) return(-1);
////		}
////	}
//
//	// Run through each vertex and rotate it
//
//	for (int i = 0 ; i < 8 ; ++i) {
//		CVector v = corner(i);
//		gDemonRenderer->rotatePoint(i, &v);
//		if (gDR->vertexList[i].x2d & 0x80000000) {
//			needToClip = 1;
//			code &= gDemonRenderer->vertexList[i].x2d;
//		} else {
//			code = 0;
//		}
//	}
//
//	// Check if box is onscreen
//
//	if (code != 0) return(0);
//
//	// Set clipper to appropriate mode
//
//	gDR->setClipperMode(needToClip);
//
//	// Setup a polygon structure
//
//	facet4Struct	f;
//	f.n = 4;
//
//	// Turn off backfacing, since we will do it ourselves outside the polygon call
//
//	gDR->setBackfaceMode(0);
//
//	int	insideBox = 1;
//	int	result = 1;
//
//	// Check our faces
//
//	for (;;) {
//
//		point	imin,imax;
//
//		min.cvtToPoint(&imin);
//		max.cvtToPoint(&imax);
//
//		f.a = -1; f.b = 0; f.c = 0; f.d = -imin.x;
//		if (visCheck(&f.a)) {
//			f.plist[0] = 0;
//			f.plist[1] = 4;
//			f.plist[2] = 6;
//			f.plist[3] = 2;
//			if (gSet->demonZFacetVisible(&f) != 0) break;
//			insideBox = 0;
//		}
//
//		f.a = 1; f.b = 0; f.c = 0; f.d = imax.x;
//		if (visCheck(&f.a)) {
//			f.plist[0] = 1;
//			f.plist[1] = 3;
//			f.plist[2] = 7;
//			f.plist[3] = 5;
//			if (gSet->demonZFacetVisible(&f) != 0) break;
//			insideBox = 0;
//		}
//
//		f.a = 0; f.b = -1; f.c = 0; f.d = -imin.y;
//		if (visCheck(&f.a)) {
//			f.plist[0] = 0;
//			f.plist[1] = 1;
//			f.plist[2] = 5;
//			f.plist[3] = 4;
//			if (gSet->demonZFacetVisible(&f) != 0) break;
//			insideBox = 0;
//		}
//
//		f.a = 0; f.b = 1; f.c = 0; f.d = imax.y;
//		if (visCheck(&f.a)) {
//			f.plist[0] = 2;
//			f.plist[1] = 6;
//			f.plist[2] = 7;
//			f.plist[3] = 3;
//			if (gSet->demonZFacetVisible(&f) != 0) break;
//			insideBox = 0;
//		}
//
//		f.a = 0; f.b = 0; f.c = -1; f.d = -imin.z;
//		if (visCheck(&f.a)) {
//			f.plist[0] = 0;
//			f.plist[1] = 2;
//			f.plist[2] = 3;
//			f.plist[3] = 1;
//			if (gSet->demonZFacetVisible(&f) != 0) break;
//			insideBox = 0;
//		}
//
//		f.a = 0; f.b = 0; f.c = 1; f.d = imax.z;
//		if (visCheck(&f.a)) {
//			f.plist[0] = 4;
//			f.plist[1] = 5;
//			f.plist[2] = 7;
//			f.plist[3] = 6;
//			if (gSet->demonZFacetVisible(&f) != 0) break;
//			insideBox = 0;
//		}
//
//		result = insideBox;
//		break;
//	}
//
//	// Make sure and restore render state
//
//	gDR->setClipperMode(1);
//	gDR->setBackfaceMode(1);
//
//	// Return visible result
//
//	return(result);
//}

//---------------------------------------------------------------------------
// CBox3D::calcPixelHeight
//
// Return approximate pixel height, according to current MRGL reference frame

//float CBox3D::calcPixelHeight() const {
//
//	// Rotate the center point
//
//	CVector p = center();
//	gDR->rotatePoint(GLOBAL_VERTEX_COUNT-1, &p);
//
//	// Fetch z coordinate
//
//	int z = gDR->vertexList[GLOBAL_VERTEX_COUNT-1].z;
//
//	// Check for behind camera, and in this case, return very large
//	// pixel height
//
//	if (z <= 0) return 99999.0;
//
//	// Compute pixel height
//
//	float h = (max.y - min.y) / (z / 256.0) * screenSizeY / ::zoom;
//
//	// Take absolute value, since screenSizeY is usually negative
//
//	h = fabs(h);
//
//	// Return it
//
//	return h;
//}

//---------------------------------------------------------------------------
// CBox3D::rayIntersect
//
// Return parametric intersection point of intersection in range [0.0,1.0]
// if intersection, or a number outside that range if no intersection.
// If returnNormal is non-NULL, the surface normal at intersection is
// returned.
//
// The ray must be in the axially-aligned coordinate space of the box.

float CBox3D::rayIntersect(const CVector &p, const CVector &delta,
	CVector *returnNormal) const {

	// This algorithm is very similar to "Fast Ray-Box Intersection,"
	// by Woo in Graphics Gems, p. 395.

	// Check for point inside box, trivial reject, and determine parametric
	// distance to each front face

	int inside = 1;

	float xt, xn;
	if (p.x < min.x) {
		xt = min.x - p.x;
		if (xt > delta.x) return -1.0F;
		xt /= delta.x;
		inside = 0;
		xn = -1.0F;
	} else if (p.x > max.x) {
		xt = max.x - p.x;
		if (xt < delta.x) return -1.0F;
		xt /= delta.x;
		inside = 0;
		xn = 1.0F;
	} else {
		xt = -1.0F;
	}

	float yt, yn;
	if (p.y < min.y) {
		yt = min.y - p.y;
		if (yt > delta.y) return -1.0F;
		yt /= delta.y;
		inside = 0;
		yn = -1.0F;
	} else if (p.y > max.y) {
		yt = max.y - p.y;
		if (yt < delta.y) return -1.0F;
		yt /= delta.y;
		inside = 0;
		yn = 1.0F;
	} else {
		yt = -1.0F;
	}

	float zt, zn;
	if (p.z < min.z) {
		zt = min.z - p.z;
		if (zt > delta.z) return -1.0F;
		zt /= delta.z;
		inside = 0;
		zn = -1.0F;
	} else if (p.z > max.z) {
		zt = max.z - p.z;
		if (zt < delta.z) return -1.0F;
		zt /= delta.z;
		inside = 0;
		zn = 1.0F;
	} else {
		zt = -1.0F;
	}

	// Inside box?

	if (inside) {
		if (returnNormal != NULL) {
			*returnNormal = -delta;
			returnNormal->normalize();
		}
		return 0.0F;
	}

	// Select farthest plane - this is
	// the plane of intersection.

	int which = 0;
	float t = xt;
	if (yt > t) {
		which = 1;
		t = yt;
	}
	if (zt > t) {
		which = 2;
		t = zt;
	}
	assert(t >= 0.0F);
	assert(t <= 1.0F);

	switch (which) {

		case 0: // intersect with yz plane
		{
			float y = p.y + delta.y*t;
			if (y < min.y || y > max.y) return -1.0F;
			float z = p.z + delta.z*t;
			if (z < min.z || z > max.z) return -1.0F;

			if (returnNormal != NULL) {
				returnNormal->x = xn;
				returnNormal->y = 0.0F;
				returnNormal->z = 0.0F;
			}

		} break;

		case 1: // intersect with xz plane
		{
			float x = p.x + delta.x*t;
			if (x < min.x || x > max.x) return -1.0F;
			float z = p.z + delta.z*t;
			if (z < min.z || z > max.z) return -1.0F;

			if (returnNormal != NULL) {
				returnNormal->x = 0.0F;
				returnNormal->y = yn;
				returnNormal->z = 0.0F;
			}

		} break;

		case 2: // intersect with xy plane
		{
			float x = p.x + delta.x*t;
			if (x < min.x || x > max.x) return -1.0F;
			float y = p.y + delta.y*t;
			if (y < min.y || y > max.y) return -1.0F;

			if (returnNormal != NULL) {
				returnNormal->x = 0.0F;
				returnNormal->y = 0.0F;
				returnNormal->z = zn;
			}

		} break;

		default:
			assert(0);
	}

	return t;
}

//---------------------------------------------------------------------------
// CBox3D::sort
//
// Make sure min's <= max's

void CBox3D::sort() {
	if (min.x > max.x) swap(min.x, max.x);
	if (min.y > max.y) swap(min.y, max.y);
	if (min.z > max.z) swap(min.z, max.z);
}


//---------------------------------------------------------------------------
// CBox3D::build
//
// Build bounding box for list of points

void CBox3D::build(int n, const CVector list[]) {
	assert(n >= 1);
	min = max = list[0];
	for (int i = 1 ; i < n ; ++i) {
		const CVector *v = &list[i];
		if (v->x < min.x) {
			min.x = v->x;
		} else if (v->x > max.x) {
			max.x = v->x;
		}
		if (v->y < min.y) {
			min.y = v->y;
		} else if (v->y > max.y) {
			max.y = v->y;
		}
		if (v->z < min.z) {
			min.z = v->z;
		} else if (v->z > max.z) {
			max.z = v->z;
		}
	}
}

void CBox3D::build(int n, const point list[]) {
	assert(n >= 1);

	// Build bounding box in integer

	int minX, maxX, minY, maxY, minZ, maxZ;
	minX = maxX = list[0].x;
	minY = maxY = list[0].y;
	minZ = maxZ = list[0].z;
	for (int i = 1 ; i < n ; ++i) {
		const point *p = &list[i];
		if (p->x < minX) {
			minX = p->x;
		} else if (p->x > maxX) {
			maxX = p->x;
		}
		if (p->y < minY) {
			minY = p->y;
		} else if (p->y > maxY) {
			maxY = p->y;
		}
		if (p->z < minZ) {
			minZ = p->z;
		} else if (p->z > maxY) {
			maxZ = p->z;
		}
	}

	// Convert to floating point form

	min.x = minX / 256.0F;
	min.y = minY / 256.0F;
	min.z = minZ / 256.0F;
	max.x = maxX / 256.0F;
	max.y = maxY / 256.0F;
	max.z = maxZ / 256.0F;
	
}

//---------------------------------------------------------------------------
// CBox3D::empty
//
// Set min/max to extreme inverted extents.  This ensures that if we add
// any point, it will effectively set the box to contain only that point,
// and that cintains() and boxesIntersect will always return false.  Other
// functions like size and radius will return invalid results.

void CBox3D::empty() {
	min.x = min.y = min.z = 1e37;
	max.x = max.y = max.z = -1e37;
}

//---------------------------------------------------------------------------
// CBox3D::isEmpty
//
// Return true if any min > max

int CBox3D::isEmpty() const {
	if (min.x > max.x) return 1;
	if (min.y > max.y) return 1;
	if (min.z > max.z) return 1;
	return 0;
}

//---------------------------------------------------------------------------
// boxesIntersect
//
// Return true if the two boxes intersect.

int boxesIntersect(const CBox3D &a, const CBox3D &b) {
	if (a.min.x > b.max.x) return 0;
	if (a.max.x < b.min.x) return 0;
	if (a.min.y > b.max.y) return 0;
	if (a.max.y < b.min.y) return 0;
	if (a.min.z > b.max.z) return 0;
	if (a.max.z < b.min.z) return 0;
	return 1;
}

/*

	CBox3D::radius - Return bounding radius

*/

float	CBox3D::radius() const {
	if ((max.x > max.y) && (max.x > max.z)) return(max.x);
	if (max.y > max.z) return(max.y);
	return(max.z);
}

/*

	CBox3D::drawBox - Draw a flat shaded box

*/

//void	CBox3D::drawBox() {
//	point	vlist[8];
//
//	// Run through each vertex and rotate it
//
//	for (int i = 0 ; i < 8 ; ++i) {
//		CVector v = corner(i);
//		v.cvtToPoint(&vlist[i]);
//	}
//
//	gSet->rotateVerticies(8,vlist);
//
//	// Setup a polygon structure
//
//	facet4Struct	f;
//	f.n = 4;
//
//	// Turn on backface culling
//
//	gDR->setBackfaceMode(1);
//
//	// Turn off 2D culling
//
//	gDR->setCullMode(0);
//
//	// Compute min/max
//
//	point	imin,imax;
//
//	min.cvtToPoint(&imin);
//	max.cvtToPoint(&imax);
//
//	// Set color
//	
//	if (gDR->getShadowMode() == 0) {
//		::texture_base = 0;
//		::opacity_base = 0;
//		gDR->vertexList[0].r = 32767;
//		gDR->vertexList[0].g = 0;
//		gDR->vertexList[0].b = 0;
//		gDR->vertexList[1].r = 0;
//		gDR->vertexList[1].g = 32767;
//		gDR->vertexList[1].b = 0;
//		gDR->vertexList[2].r = 0;
//		gDR->vertexList[2].g = 0;
//		gDR->vertexList[2].b = 32767;
//		gDR->vertexList[3].r = 32767;
//		gDR->vertexList[3].g = 32767;
//		gDR->vertexList[3].b = 0;
//		gDR->vertexList[4].r = 0;
//		gDR->vertexList[4].g = 32767;
//		gDR->vertexList[4].b = 32767;
//		gDR->vertexList[5].r = 32767;
//		gDR->vertexList[5].g = 0;
//		gDR->vertexList[5].b = 32767;
//		gDR->vertexList[6].r = 32767;
//		gDR->vertexList[6].g = 32767;
//		gDR->vertexList[6].b = 32767;
//		gDR->vertexList[7].r = 0;
//		gDR->vertexList[7].g = 0;
//		gDR->vertexList[7].b = 0;
//	}
//
//	// Render face
//
//	f.a = -1; f.b = 0; f.c = 0; f.d = -imin.x;
//	f.plist[0] = 0;
//	f.plist[1] = 4;
//	f.plist[2] = 6;
//	f.plist[3] = 2;
//	gDR->demonFacet(&f,POLY_ZBUFFER | POLY_GOURAUD | POLY_GOURAUD_RGB);
//
//	f.a = 1; f.b = 0; f.c = 0; f.d = imax.x;
//	f.plist[0] = 1;
//	f.plist[1] = 3;
//	f.plist[2] = 7;
//	f.plist[3] = 5;
//	gDR->demonFacet(&f,POLY_ZBUFFER | POLY_GOURAUD | POLY_GOURAUD_RGB);
//
//	f.a = 0; f.b = -1; f.c = 0; f.d = -imin.y;
//	f.plist[0] = 0;
//	f.plist[1] = 1;
//	f.plist[2] = 5;
//	f.plist[3] = 4;
//	gDR->demonFacet(&f,POLY_ZBUFFER | POLY_GOURAUD | POLY_GOURAUD_RGB);
//
//	f.a = 0; f.b = 1; f.c = 0; f.d = imax.y;
//	f.plist[0] = 2;
//	f.plist[1] = 6;
//	f.plist[2] = 7;
//	f.plist[3] = 3;
//	gDR->demonFacet(&f,POLY_ZBUFFER | POLY_GOURAUD | POLY_GOURAUD_RGB);
//
//	f.a = 0; f.b = 0; f.c = -1; f.d = -imin.z;
//	f.plist[0] = 0;
//	f.plist[1] = 2;
//	f.plist[2] = 3;
//	f.plist[3] = 1;
//	gDR->demonFacet(&f,POLY_ZBUFFER | POLY_GOURAUD | POLY_GOURAUD_RGB);
//
//	f.a = 0; f.b = 0; f.c = 1; f.d = imax.z;
//	f.plist[0] = 4;
//	f.plist[1] = 5;
//	f.plist[2] = 7;
//	f.plist[3] = 6;
//	gDR->demonFacet(&f,POLY_ZBUFFER | POLY_GOURAUD | POLY_GOURAUD_RGB);
//
//}

//---------------------------------------------------------------------------
// CBox3D::closestPoint
//
// Return the closest point in the box to another point

CVector	CBox3D::closestPoint(const CVector &p) const {
	CVector r = p;
	if (r.x < min.x) r.x = min.x;
	if (r.x > max.x) r.x = max.x;
	if (r.y < min.y) r.y = min.y;
	if (r.y > max.y) r.y = max.y;
	if (r.z < min.z) r.z = min.z;
	if (r.z > max.z) r.z = max.z;
	return r;
}

//---------------------------------------------------------------------------
// CBox3D::intersectSphere
//
// Return true if we intersect the sphere

int	CBox3D::intersectSphere(const CVector &center, float radius) const {

	// Find closest point within box to the center of the sphere

	CVector p = closestPoint(center);

	// Check if distance to this point is within tolerance

	return distanceSq(p,center) <= radius*radius;
}
