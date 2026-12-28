/*

SIMMATH.CPP - Math utitlies to make sure results are same
              across different platforms	

Revision History:

02/28/98	GS and nothing but the GS ...until the Bone came along
		Initial version

*/

#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <math.h>
#include "simmath.h"

#include "global.h"
#include "main.h"
#include "sim.h"
#include "2d.h"

/////////////////////////////////////////////////////////////////////////////
//
// Only in a truly classless system, can files like this exist.
//
/////////////////////////////////////////////////////////////////////////////

float	wrapPi(float x) {
	int	n;
	float	y;

	n = (int)(x / (2.0F * PI));
	y = x - ((float)n) * TWOPI;

	if (y > PI) {
		y = y - TWOPI;
	}

	if (y < -PI) y = y + TWOPI;

	return(y);
}

float	wrap2Pi(float x) {
	int	n;
	float	y;

	n = (int)(x / (2.0F * PI));
	y = x - ((float)n) * 2.0F * PI;

	if (y > TWOPI) y = y - TWOPI;
	if (y < 0.0F) y += TWOPI;

	return(y);
}

float	simRand() {
	float	x;

	x = (float)rand() / (float)RAND_MAX;
	x -= 0.5F;
	x *= 2.0F;

	return(x);
}

/*

	simAtan2()

*/

float	simAtan2(float x, float y) {
	float	z;

	if ( x == 0.0F )
	{
		if ( y < 0.0F )
		{
			return(PI);
		} else
		{
			return(0.0F);
		}
	}
	if ( y == 0.0F )
	{
		if ( x < 0.0F )
		{
			return(-PIOVERTWO);
		} else
		{
			return(PIOVERTWO);
		}
	}

	z = (float)atan2(x,y);

	return(z);
}

/*

	simAsin()

*/

float	simAsin(float x) {
	float	y;

	if ( x <= -1.0F )
	{
		return(-PIOVERTWO);
	} else if ( x >= 1.0F )
	{
		return(PIOVERTWO);
	}

	y = (float)asin(x);

	return(y);
}

/*

	simAcos()

*/

float	simAcos(float x) {
	float	y;

	if ( x <= -1.0F )
	{
		return(PI);
	} else if ( x >= 1.0F )
	{
		return(0.0F);
	}

	y = (float)acos(x);
	
	return(y);
}
